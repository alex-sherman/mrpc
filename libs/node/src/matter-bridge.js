import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { DoorLockClient } from "@matter/main/behaviors/door-lock";
import { LevelControlClient } from "@matter/main/behaviors/level-control";
import { OnOffClient } from "@matter/main/behaviors/on-off";
import { DoorLock } from "@matter/main/clusters";
import { ManualPairingCodeCodec } from "@matter/main/types";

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
  constructor(server, mrpc, { storagePath = ".data" } = {}) {
    this.server = server;
    this.mrpc = mrpc;
    this.configPath = path.resolve(storagePath, "matter-devices.json");
    this.config = this.loadConfig();
    this.registeredUuids = new Map(); // key -> uuid
    this.watchedNodes = new Set();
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

    if (hasBehavior(endpoint, OnOffClient)) {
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
      // Use gamma 2.2 so slider positions match perceived brightness.
      const GAMMA = 2.2;
      let levelInFlight = null;
      let pendingLevel = null;
      services.level = async (value) => {
        if (value === null || value === undefined) {
          const level = endpoint.stateOf(LevelControlClient).currentLevel;
          if (!level) {
            return 0;
          }
          return Math.round(Math.pow(Math.max(0, Math.min(254, level)) / 254, 1 / GAMMA) * 100) / 100;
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
              const matterLevel = target <= 0
                ? 0
                : Math.max(1, Math.round(Math.pow(target, GAMMA) * 254));
              await endpoint.commandsOf(LevelControlClient).moveToLevelWithOnOff({
                level: matterLevel,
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
        const defaultAlias = preferredAlias && synced.length === 0
          ? preferredAlias
          : `${node.id}_${endpoint.number}`;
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
