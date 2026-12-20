#!/usr/bin/env node
/**
 * @license
 * Copyright 2022-2025 Matter.js Authors
 * SPDX-License-Identifier: Apache-2.0
 */

import path from "node:path";
import { Endpoint, Environment, Logger, ServerNode, StorageService, VendorId } from "@matter/main";
import { BridgedDeviceBasicInformationServer } from "@matter/main/behaviors/bridged-device-basic-information";
import { OnOffLightDevice } from "@matter/main/devices/on-off-light";
import { DoorLockDevice } from "@matter/main/devices/door-lock";
import { AggregatorEndpoint } from "@matter/main/endpoints/aggregator";
import MRPC from "../src/mrpc.js";
import { DoorLock } from "@matter/main/clusters";
import { MatterBridge } from "../src/matter-bridge.js";
import { parseProxyArgs, startProxy } from "./proxy.js";

function parseStoragePath(argv) {
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--storage-path" && argv[i + 1]) {
      return argv[i + 1];
    }
    if (arg.startsWith("--storage-path=")) {
      return arg.slice("--storage-path=".length);
    }
  }
  return ".data";
}

/** Initialize configuration values */
const uniqueId = "1763334410562";
const argv = process.argv.slice(2);
const storagePath = parseStoragePath(argv);

const storageService = Environment.default.get(StorageService);
storageService.location = storagePath;
Logger.level = "INFO";

const server = await ServerNode.create({
  id: uniqueId,

  productDescription: {
    name: "MRPC Matter Hub",
    deviceType: AggregatorEndpoint.deviceType,
  },

  // Provide defaults for the BasicInformation cluster on the Root endpoint
  // Optional: If Omitted some development defaults are used
  basicInformation: {
    vendorName: "alex-sherman",
    vendorId: VendorId(0xfff1),
    nodeLabel: "MRPC Matter Hub",
    productName: "MRPC Matter Hub",
    productLabel: "MRPC Matter Hub",
    productId: 0x8000,
    serialNumber: `matterjs-${uniqueId}`,
    uniqueId,
  },
});

const aggregator = new Endpoint(AggregatorEndpoint, { id: "aggregator" });
await server.add(aggregator);

let mrpc = new MRPC();
let lights = ["Dining", "Office", "LivingRoom", "Nook", "Bedroom"];
let locks = ["Garage"];

for (let i = 0; i < lights.length; i++) {
  const name = `${lights[i]}`;

  const endpoint = new Endpoint(OnOffLightDevice.with(BridgedDeviceBasicInformationServer), {
    id: `onoff-${i}`,
    bridgedDeviceBasicInformation: {
      nodeLabel: name, // Main end user name for the device
      productName: name,
      productLabel: name,
      serialNumber: `node-matter-${uniqueId}-${i}`,
      reachable: true,
    },
  });
  await aggregator.add(endpoint);

  endpoint.events.onOff.onOff$Changed.on(async (value) => {
    try {
      await mrpc.call(`${lights[i]}.light`, value);
    } catch {}
  });
}

for (let i = 0; i < locks.length; i++) {
  const name = `${locks[i]}`;

  const endpoint = new Endpoint(DoorLockDevice.with(BridgedDeviceBasicInformationServer), {
    id: `lock-${i}`,
    bridgedDeviceBasicInformation: {
      nodeLabel: name, // Main end user name for the device
      productName: name,
      productLabel: name,
      serialNumber: `node-matter-lock-${uniqueId}-${i}`,
      reachable: true,
    },
    doorLock: {
      lockState: DoorLock.LockState.Locked,
      lockType: DoorLock.LockType.CylindricalLock,
      actuatorEnabled: true,
      operatingMode: DoorLock.OperatingMode.Normal,
    },
  });
  await aggregator.add(endpoint);
  endpoint.events.doorLock.lockState$Changed.on(async (state) => {
    if (state === DoorLock.LockState.Locked) return;
    try {
      await mrpc.call(`${locks[i]}.open`, true);
    } catch {}
    await endpoint.set({ doorLock: { lockState: DoorLock.LockState.Locked } });
  });
}

const matterBridge = new MatterBridge(server, mrpc, { storagePath });
const proxyOpts = parseProxyArgs(argv, { tokenFile: path.join(storagePath, "proxy-token") });
const proxyServer = proxyOpts.enabled ? startProxy(mrpc, { ...proxyOpts, matterBridge }) : null;

await server.start();
matterBridge.start();
server.lifecycle.offline.on(() => {
  if (proxyServer) {
    proxyServer.close();
  }
  mrpc.close();
});
