import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { BridgedDeviceBasicInformationClient } from "@matter/main/behaviors/bridged-device-basic-information";
import { DoorLockClient } from "@matter/main/behaviors/door-lock";
import { LevelControlClient } from "@matter/main/behaviors/level-control";
import { OnOffClient } from "@matter/main/behaviors/on-off";
import { RelativeHumidityMeasurementClient } from "@matter/main/behaviors/relative-humidity-measurement";
import { TemperatureMeasurementClient } from "@matter/main/behaviors/temperature-measurement";
import { ThermostatClient } from "@matter/main/behaviors/thermostat";
import { DoorLock, Thermostat } from "@matter/main/clusters";
import { ManualPairingCodeCodec } from "@matter/main/types";

const THERMOSTAT_MODES = {
  off: Thermostat.SystemMode.Off,
  auto: Thermostat.SystemMode.Auto,
  cool: Thermostat.SystemMode.Cool,
  heat: Thermostat.SystemMode.Heat,
};
const VALID_THERMOSTAT_MODE_NUMS = new Set(Object.values(THERMOSTAT_MODES));

function centiToNum(raw) {
  return raw == null ? null : Math.round(raw) / 100;
}

function numToCenti(raw, minC = 7, maxC = 35) {
  const num = Number(raw);
  if (!Number.isFinite(num)) {
    throw new Error(`Invalid temperature value: ${raw}`);
  }
  const clamped = Math.max(minC, Math.min(maxC, num));
  return Math.round(clamped * 100);
}

function parseSystemMode(raw) {
  if (typeof raw === "string") {
    const mapped = THERMOSTAT_MODES[raw.trim().toLowerCase()];
    if (mapped !== undefined) {
      return mapped;
    }
  } else if (typeof raw === "number" && VALID_THERMOSTAT_MODE_NUMS.has(raw)) {
    return raw;
  }
  throw new Error(`Invalid thermostat systemMode: ${raw}`);
}

function getBridgedLabel(endpoint) {
  if (!hasBehavior(endpoint, BridgedDeviceBasicInformationClient)) {
    return null;
  }
  try {
    const label = endpoint.stateOf(BridgedDeviceBasicInformationClient)?.nodeLabel;
    if (typeof label === "string" && label.trim()) {
      return label.trim().replace(/\s+/g, "");
    }
  } catch {}
  return null;
}

function collectEndpoints(root, out = []) {
  for (const part of root.parts) {
    out.push(part);
    collectEndpoints(part, out);
  }
  return out;
}

function hasBehavior(endpoint, BehaviorType) {
  try {
    return Boolean(endpoint.behaviors?.has?.(BehaviorType));
  } catch {
    return false;
  }
}

export class MatterBridge {
  constructor(server, mrpc, { storagePath = ".data", maxHistoryBytes = 10 * 1024 * 1024 } = {}) {
    this.server = server;
    this.mrpc = mrpc;
    this.configPath = path.resolve(storagePath, "matter-devices.json");
    this.historyPath = path.resolve(storagePath, "temperature-history.jsonl");
    this.historyArchivePath = path.resolve(storagePath, "temperature-history.1.jsonl");
    this.maxHistoryBytes = maxHistoryBytes;
    this.config = this.loadConfig();
    this.registeredUuids = new Map(); // key -> uuid
    this.watchedNodes = new Set();
    this.subscribedEndpoints = new Set(); // `${key}:${metric}` -> telemetry subscribed
  }

  appendHistory(record) {
    try {
      fs.mkdirSync(path.dirname(this.historyPath), { recursive: true });
      const line = `${JSON.stringify({ ts: new Date().toISOString(), ...record })}\n`;
      if (this.maxHistoryBytes > 0 && fs.existsSync(this.historyPath)) {
        const size = fs.statSync(this.historyPath).size;
        if (size + Buffer.byteLength(line, "utf8") > this.maxHistoryBytes) {
          fs.renameSync(this.historyPath, this.historyArchivePath);
        }
      }
      fs.appendFileSync(this.historyPath, line, "utf8");
    } catch (err) {
      console.error("Failed to append temperature-history.jsonl:", err.message);
    }
  }

  readHistory({ key = null, alias = null, metric = null, since = null, limit = 500 } = {}) {
    const files = [this.historyArchivePath, this.historyPath].filter((p) => fs.existsSync(p));
    if (files.length === 0) {
      return [];
    }
    const max = Math.max(1, Math.min(10000, Number(limit) || 500));
    let sinceMs = null;
    if (since != null && since !== "") {
      const asNum = Number(since);
      sinceMs = Number.isFinite(asNum) ? asNum : Date.parse(String(since));
      if (Number.isNaN(sinceMs)) {
        sinceMs = null;
      }
    }
    const out = [];
    for (const filePath of files) {
      const lines = fs.readFileSync(filePath, "utf8").split("\n").filter(Boolean);
      for (const line of lines) {
        let row;
        try {
          row = JSON.parse(line);
        } catch {
          continue;
        }
        if (key && row.key !== key) {
          continue;
        }
        if (alias && row.alias !== alias) {
          continue;
        }
        if (metric && row.metric !== metric) {
          continue;
        }
        if (sinceMs !== null) {
          const tsMs = Date.parse(row.ts);
          if (Number.isNaN(tsMs) || tsMs < sinceMs) {
            continue;
          }
        }
        out.push(row);
      }
    }
    return out.length > max ? out.slice(out.length - max) : out;
  }

  subscribeTelemetry(node, endpoint, key, entry) {
    const alias = entry.aliases?.[0] || key;
    const recordMetric = (metric, raw) => {
      const value = centiToNum(raw);
      if (value === null) {
        return;
      }
      this.appendHistory({ key, nodeId: node.id, endpoint: endpoint.number, alias, metric, value });
    };

    const subscribeMetric = (metric, behavior, readRaw, getEvent) => {
      const subKey = `${key}:${metric}`;
      if (this.subscribedEndpoints.has(subKey) || !hasBehavior(endpoint, behavior)) {
        return;
      }
      try {
        recordMetric(metric, readRaw());
        const event = getEvent();
        if (typeof event?.on !== "function") {
          return;
        }
        event.on((val) => {
          recordMetric(metric, val);
        });
        this.subscribedEndpoints.add(subKey);
      } catch (err) {
        console.error(`Failed to subscribe ${metric} on ${key}:`, err.message);
      }
    };

    subscribeMetric(
      "temperature",
      TemperatureMeasurementClient,
      () => endpoint.stateOf(TemperatureMeasurementClient).measuredValue,
      () => endpoint.events?.temperatureMeasurement?.measuredValue$Changed,
    );
    subscribeMetric(
      "humidity",
      RelativeHumidityMeasurementClient,
      () => endpoint.stateOf(RelativeHumidityMeasurementClient).measuredValue,
      () => endpoint.events?.relativeHumidityMeasurement?.measuredValue$Changed,
    );
    subscribeMetric(
      "thermostat_temperature",
      ThermostatClient,
      () => endpoint.stateOf(ThermostatClient).localTemperature,
      () => endpoint.events?.thermostat?.localTemperature$Changed,
    );
  }

  loadConfig() {
    try {
      if (fs.existsSync(this.configPath)) {
        const raw = JSON.parse(fs.readFileSync(this.configPath, "utf8"));
        if (raw && typeof raw === "object") {
          return raw;
        }
      }
    } catch (err) {
      console.error("Failed to read matter-devices.json:", err.message);
    }
    return {};
  }

  saveConfig() {
    fs.mkdirSync(path.dirname(this.configPath), { recursive: true });
    fs.writeFileSync(this.configPath, `${JSON.stringify(this.config, null, 2)}\n`, { mode: 0o600 });
  }

  get peers() {
    return this.server.peers ?? this.server.nodes;
  }

  start() {
    const peers = this.peers;
    for (const node of peers) {
      this.watchNode(node);
    }
    peers.added.on((node) => this.watchNode(node));
  }

  watchNode(node) {
    if (this.watchedNodes.has(node.id)) {
      return;
    }
    this.watchedNodes.add(node.id);
    const attach = () => {
      this.syncNode(node);
      node.parts.added.on(() => this.syncNode(node));
      node.events?.commissioning?.peerAddress$Changed?.on?.(() => this.syncNode(node));
    };
    if (node.lifecycle?.isReady) {
      attach();
    } else {
      node.lifecycle?.ready?.on?.(attach);
    }
  }

  buildServices(endpoint, entry) {
    const services = {};

    if (hasBehavior(endpoint, DoorLockClient)) {
      services.lock = async (value) => {
        if (value === null || value === undefined) {
          const state = endpoint.stateOf(DoorLockClient).lockState;
          return state === DoorLock.LockState.Locked;
        }
        const pinCode = entry.pin ? new Uint8Array(Buffer.from(String(entry.pin))) : undefined;
        const cmd = pinCode ? { pinCode } : {};
        if (value) {
          await endpoint.commandsOf(DoorLockClient).lockDoor(cmd);
          return true;
        } else {
          await endpoint.commandsOf(DoorLockClient).unlockDoor(cmd);
          return false;
        }
      };
    }

    const isThermostat = hasBehavior(endpoint, ThermostatClient);

    if (isThermostat) {
      const readThermostatState = () => {
        const state = endpoint.stateOf(ThermostatClient);
        return {
          localTemperatureC: centiToNum(state.localTemperature),
          occupiedHeatingSetpointC: centiToNum(state.occupiedHeatingSetpoint),
          occupiedCoolingSetpointC: centiToNum(state.occupiedCoolingSetpoint),
          systemMode: state.systemMode ?? null,
        };
      };

      let thermoInFlight = null;
      let pendingPatch = null;

      services.thermostat = async (value) => {
        if (value === null || value === undefined) {
          return readThermostatState();
        }
        if (typeof value !== "object" || Array.isArray(value)) {
          throw new Error("Thermostat update must be an object");
        }

        const patch = {};
        if (value.systemMode !== undefined && value.systemMode !== null) {
          patch.systemMode = parseSystemMode(value.systemMode);
        }
        if (value.occupiedHeatingSetpointC !== undefined && value.occupiedHeatingSetpointC !== null) {
          patch.occupiedHeatingSetpoint = numToCenti(value.occupiedHeatingSetpointC);
        }
        if (value.occupiedCoolingSetpointC !== undefined && value.occupiedCoolingSetpointC !== null) {
          patch.occupiedCoolingSetpoint = numToCenti(value.occupiedCoolingSetpointC);
        }
        if (Object.keys(patch).length === 0) {
          throw new Error("No valid thermostat fields provided");
        }

        pendingPatch = pendingPatch ? { ...pendingPatch, ...patch } : patch;
        if (!thermoInFlight) {
          thermoInFlight = (async () => {
            while (pendingPatch !== null) {
              const nextPatch = pendingPatch;
              pendingPatch = null;
              await endpoint.setStateOf(ThermostatClient, nextPatch);
            }
          })().finally(() => {
            thermoInFlight = null;
          });
        }
        await thermoInFlight;
        return readThermostatState();
      };
    }

    if (hasBehavior(endpoint, TemperatureMeasurementClient)) {
      services.temperature = async () => centiToNum(endpoint.stateOf(TemperatureMeasurementClient).measuredValue);
    }

    if (hasBehavior(endpoint, RelativeHumidityMeasurementClient)) {
      services.humidity = async () => centiToNum(endpoint.stateOf(RelativeHumidityMeasurementClient).measuredValue);
    }

    if (!isThermostat && hasBehavior(endpoint, OnOffClient)) {
      services.light = async (value) => {
        if (value === null || value === undefined) {
          return Boolean(endpoint.stateOf(OnOffClient).onOff);
        }
        if (value) {
          await endpoint.commandsOf(OnOffClient).on();
          return true;
        } else {
          await endpoint.commandsOf(OnOffClient).off();
          return false;
        }
      };
    }

    if (hasBehavior(endpoint, LevelControlClient)) {
      // Coalesce overlapping level writes per endpoint (latest-value-wins) so slider
      // drags don't flood Matter bulbs and drop their subscriptions.
      let levelInFlight = null;
      let pendingLevel = null;
      services.level = async (value) => {
        if (value === null || value === undefined) {
          const level = endpoint.stateOf(LevelControlClient).currentLevel;
          return level == null ? 0 : Math.round((level / 254) * 100) / 100;
        }
        const clamped = Math.max(0, Math.min(1, Number(value)));
        if (Number.isNaN(clamped)) {
          throw new Error("Invalid level value");
        }
        pendingLevel = clamped;
        if (!levelInFlight) {
          levelInFlight = (async () => {
            while (pendingLevel !== null) {
              const target = pendingLevel;
              pendingLevel = null;
              await endpoint.commandsOf(LevelControlClient).moveToLevelWithOnOff({
                level: Math.round(target * 254),
                transitionTime: 2,
                optionsMask: {},
                optionsOverride: {},
              });
            }
          })().finally(() => {
            levelInFlight = null;
          });
        }
        await levelInFlight;
        return clamped;
      };
    }

    return services;
  }

  syncNode(node, preferredAlias = null) {
    if (!node.lifecycle?.isReady) {
      return [];
    }
    // Only expose commissioned peer nodes.
    const peerAddress = node.state?.commissioning?.peerAddress;
    if (!peerAddress) {
      return [];
    }

    const endpoints = collectEndpoints(node);
    const synced = [];
    let dirty = false;

    for (const endpoint of endpoints) {
      const key = `${node.id}:${endpoint.number}`;
      const existing = this.config[key];
      const probeEntry = existing || {};
      const services = this.buildServices(endpoint, probeEntry);
      if (Object.keys(services).length === 0) {
        continue;
      }

      let entry = existing;
      if (!entry) {
        const bridgedLabel = getBridgedLabel(endpoint);
        const defaultAlias = preferredAlias && synced.length === 0
          ? preferredAlias
          : (bridgedLabel || `${node.id}_${endpoint.number}`);
        entry = {
          uuid: crypto.randomUUID(),
          aliases: [defaultAlias],
        };
        this.config[key] = entry;
        dirty = true;
      } else if (preferredAlias && synced.length === 0 && !entry.aliases.includes(preferredAlias)) {
        entry.aliases = [preferredAlias];
        dirty = true;
      }

      // Rebuild services bound to the persisted entry (in case pin is configured).
      const boundServices = this.buildServices(endpoint, entry);
      this.mrpc.registerNode({
        uuid: entry.uuid,
        aliases: entry.aliases,
        services: boundServices,
      });
      this.registeredUuids.set(key, entry.uuid);
      this.subscribeTelemetry(node, endpoint, key, entry);
      synced.push({
        key,
        nodeId: node.id,
        endpoint: endpoint.number,
        uuid: entry.uuid,
        aliases: entry.aliases,
        services: Object.keys(boundServices),
      });
    }

    if (dirty) {
      this.saveConfig();
    }
    return synced;
  }

  async pair({ pairingCode, alias = null, pin = null, timeoutSeconds = 60 }) {
    if (!pairingCode || typeof pairingCode !== "string") {
      throw new Error("Missing pairingCode");
    }
    const cleanCode = pairingCode.trim();
    const timeout = timeoutSeconds * 1000;
    let commissionOpts;
    if (/^MT:/i.test(cleanCode)) {
      commissionOpts = { pairingCode: cleanCode, timeout };
    } else {
      const decoded = ManualPairingCodeCodec.decode(cleanCode);
      commissionOpts = {
        shortDiscriminator: decoded.shortDiscriminator,
        passcode: decoded.passcode,
        timeout,
      };
    }
    const node = await this.peers.commission(commissionOpts);
    this.watchNode(node);
    const synced = this.syncNode(node, alias ? alias.trim() : null);
    if (pin && synced.length > 0) {
      this.config[synced[0].key].pin = String(pin);
      this.saveConfig();
      this.syncNode(node);
    }
    return {
      nodeId: node.id,
      devices: synced,
    };
  }

  setAlias(key, aliases) {
    const entry = this.config[key];
    if (!entry) {
      throw new Error(`Unknown Matter device key: ${key}`);
    }
    const list = (Array.isArray(aliases) ? aliases : [aliases])
      .map((a) => String(a).trim())
      .filter(Boolean);
    if (list.length === 0) {
      throw new Error("At least one alias is required");
    }
    entry.aliases = list;
    this.saveConfig();
    const nodeId = key.split(":")[0];
    const node = this.peers.get(nodeId);
    if (node) {
      this.syncNode(node);
    }
    return { key, ...entry };
  }

  async unpair(nodeId) {
    const node = this.peers.get(nodeId);
    if (!node) {
      throw new Error(`Unknown Matter node: ${nodeId}`);
    }
    try {
      await node.delete();
    } catch {
      await node.erase();
    }
    for (const [key, uuid] of this.registeredUuids.entries()) {
      if (key.startsWith(`${nodeId}:`)) {
        this.mrpc.unregisterNode(uuid);
        this.registeredUuids.delete(key);
        delete this.config[key];
      }
    }
    this.saveConfig();
    return { removed: nodeId };
  }

  listDevices() {
    const result = [];
    for (const node of this.peers) {
      if (!node.lifecycle?.isReady) {
        continue;
      }
      const peerAddress = node.state?.commissioning?.peerAddress;
      if (!peerAddress) {
        continue;
      }
      const online = Boolean(node.lifecycle?.isOnline);
      const endpoints = collectEndpoints(node);
      for (const endpoint of endpoints) {
        const key = `${node.id}:${endpoint.number}`;
        const entry = this.config[key];
        const services = this.buildServices(endpoint, entry || {});
        if (Object.keys(services).length === 0) {
          continue;
        }
        result.push({
          key,
          nodeId: node.id,
          endpoint: endpoint.number,
          uuid: entry?.uuid || null,
          aliases: entry?.aliases || [],
          services: Object.keys(services),
          online,
        });
      }
    }
    return result;
  }
}
