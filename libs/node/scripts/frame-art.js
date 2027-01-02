#!/usr/bin/env bun
// Samsung Frame TV Art Mode CLI.
// Run with Bun (Node 22's built-in undici WebSocket stalls on com.samsung.art-app).
//
// Usage:
//   bun libs/node/scripts/frame-art.js list
//   bun libs/node/scripts/frame-art.js status
//   bun libs/node/scripts/frame-art.js select <content_id>
//   bun libs/node/scripts/frame-art.js delete <content_id>
//   bun libs/node/scripts/frame-art.js upload <image_path> [--crop-y 0..1] [--matte none] [--no-select]
//
// Env:
//   FRAME_TV_HOST (default: 192.168.1.203)
//   FRAME_TV_PORT (default: 8001)
//   FRAME_TV_CLIENT_NAME (default: LivingRoomArt)

import { execFileSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import tls from "node:tls";

const TV_HOST = process.env.FRAME_TV_HOST || "192.168.1.203";
const TV_PORT = Number(process.env.FRAME_TV_PORT || 8001);
const CLIENT_NAME = process.env.FRAME_TV_CLIENT_NAME || "LivingRoomArt";
const TARGET_W = 3840;
const TARGET_H = 2160;
const TARGET_RATIO = TARGET_W / TARGET_H;

function parseArgs(argv) {
  const positional = [];
  const flags = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--no-select") {
      flags.noSelect = true;
    } else if (arg === "--keep-temp") {
      flags.keepTemp = true;
    } else if (arg === "--crop-y" && i + 1 < argv.length) {
      flags.cropY = Number(argv[++i]);
    } else if (arg === "--crop-x" && i + 1 < argv.length) {
      flags.cropX = Number(argv[++i]);
    } else if (arg === "--matte" && i + 1 < argv.length) {
      flags.matte = argv[++i];
    } else {
      positional.push(arg);
    }
  }
  return { cmd: positional[0], rest: positional.slice(1), flags };
}

function cropTo16x9(srcPath, { cropX = 0.5, cropY = 0.5 } = {}) {
  const absSrc = path.resolve(srcPath);
  if (!fs.existsSync(absSrc)) {
    throw new Error(`File not found: ${absSrc}`);
  }

  const probeJson = execFileSync(
    "ffprobe",
    ["-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "json", absSrc],
    { encoding: "utf8" },
  );
  const stream = JSON.parse(probeJson).streams?.[0];
  if (!stream?.width || !stream?.height) {
    throw new Error(`Could not determine image dimensions for ${absSrc}`);
  }

  const srcW = Number(stream.width);
  const srcH = Number(stream.height);
  const srcRatio = srcW / srcH;

  let cropW = srcW;
  let cropH = srcH;
  let offsetX = 0;
  let offsetY = 0;

  if (srcRatio > TARGET_RATIO) {
    cropW = Math.round(srcH * TARGET_RATIO);
    const fx = Math.max(0, Math.min(1, cropX));
    offsetX = Math.round((srcW - cropW) * fx);
  } else if (srcRatio < TARGET_RATIO) {
    cropH = Math.round(srcW / TARGET_RATIO);
    const fy = Math.max(0, Math.min(1, cropY));
    offsetY = Math.round((srcH - cropH) * fy);
  }

  const outPath = path.join(os.tmpdir(), `frame-art-${crypto.randomUUID()}.jpg`);
  const filter = `crop=${cropW}:${cropH}:${offsetX}:${offsetY},scale=${TARGET_W}:${TARGET_H}:flags=lanczos`;
  execFileSync(
    "ffmpeg",
    ["-y", "-loglevel", "error", "-i", absSrc, "-vf", filter, "-q:v", "2", outPath],
    { stdio: "inherit" },
  );
  return { outPath, srcW, srcH, cropW, cropH, offsetX, offsetY };
}

function connectArtWs(timeoutMs = 20000) {
  const nameB64 = Buffer.from(CLIENT_NAME).toString("base64");
  const wsUrl = `ws://${TV_HOST}:${TV_PORT}/api/v2/channels/com.samsung.art-app?name=${encodeURIComponent(nameB64)}`;
  const ws = new WebSocket(wsUrl);

  const sendArt = (payload) => {
    ws.send(JSON.stringify({
      method: "ms.channel.emit",
      params: {
        event: "art_app_request",
        to: "host",
        data: JSON.stringify(payload),
      },
    }));
  };

  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      ws.close();
      reject(new Error(`Timed out waiting for ms.channel.ready from ${TV_HOST}:${TV_PORT}`));
    }, timeoutMs);

    ws.onerror = (err) => {
      clearTimeout(timer);
      reject(err instanceof Error ? err : new Error("WebSocket error"));
    };

    ws.onmessage = (evt) => {
      let msg;
      try {
        msg = JSON.parse(String(evt.data));
      } catch {
        return;
      }
      if (msg.event === "ms.channel.ready") {
        clearTimeout(timer);
        resolve({ ws, sendArt });
      }
    };
  });
}

function waitForD2d(ws, predicate, timeoutMs = 20000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      reject(new Error("Timed out waiting for Frame TV d2d response"));
    }, timeoutMs);

    const prevHandler = ws.onmessage;
    ws.onmessage = (evt) => {
      let msg;
      try {
        msg = JSON.parse(String(evt.data));
      } catch {
        return;
      }
      if (msg.event !== "d2d_service_message") {
        return;
      }
      let data = msg.data;
      if (typeof data === "string") {
        try {
          data = JSON.parse(data);
        } catch {
          return;
        }
      }
      if (data.event === "error") {
        clearTimeout(timer);
        ws.onmessage = prevHandler;
        reject(new Error(`Frame TV error: ${JSON.stringify(data)}`));
        return;
      }
      if (predicate(data)) {
        clearTimeout(timer);
        ws.onmessage = prevHandler;
        resolve(data);
      }
    };
  });
}

function uploadD2dSocket(connInfo, imgBuf) {
  const ip = connInfo.ip || TV_HOST;
  const port = Number(connInfo.port);
  const secured = Boolean(connInfo.secured);
  const header = Buffer.from(JSON.stringify({
    num: 0,
    total: 1,
    fileLength: imgBuf.length,
    fileName: "dummy",
    fileType: "jpg",
    secKey: connInfo.key,
    version: "0.0.1",
  }), "utf8");
  const lenBuf = Buffer.alloc(4);
  lenBuf.writeUInt32BE(header.length, 0);

  return new Promise((resolve, reject) => {
    const onConnect = (sock) => {
      sock.write(lenBuf);
      sock.write(header);
      sock.write(imgBuf);
      sock.end();
      resolve();
    };
    const sock = secured
      ? tls.connect({ host: ip, port, rejectUnauthorized: false }, () => onConnect(sock))
      : net.createConnection({ host: ip, port }, () => onConnect(sock));
    sock.on("error", reject);
  });
}

function formatImageDate(date = new Date()) {
  const pad = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}:${pad(date.getMonth() + 1)}:${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

async function main() {
  const { cmd, rest, flags } = parseArgs(process.argv.slice(2));
  if (!cmd || ["list", "status", "select", "delete", "upload"].indexOf(cmd) === -1) {
    console.error("Usage: bun libs/node/scripts/frame-art.js <list|status|select|delete|upload> [args]");
    process.exit(1);
  }

  let tempFile = null;
  let imgBuf = null;
  if (cmd === "upload") {
    const src = rest[0];
    if (!src) {
      console.error("Usage: bun libs/node/scripts/frame-art.js upload <image_path> [--crop-x 0..1] [--crop-y 0..1] [--matte none] [--no-select]");
      process.exit(1);
    }
    const crop = cropTo16x9(src, { cropX: flags.cropX ?? 0.5, cropY: flags.cropY ?? 0.5 });
    tempFile = crop.outPath;
    imgBuf = fs.readFileSync(crop.outPath);
    console.log(`Cropped ${crop.srcW}x${crop.srcH} -> ${crop.cropW}x${crop.cropH} (offset ${crop.offsetX},${crop.offsetY}) -> ${TARGET_W}x${TARGET_H} (${imgBuf.length} bytes)`);
  }

  const { ws, sendArt } = await connectArtWs();
  try {
    if (cmd === "status") {
      const id1 = crypto.randomUUID();
      const pArt = waitForD2d(ws, (d) => d.request_id === id1 || d.id === id1 || d.event === "artmode_status" || d.event === "get_artmode_status");
      sendArt({ request: "get_artmode_status", id: id1, request_id: id1 });
      const artStatus = await pArt;

      const id2 = crypto.randomUUID();
      const pCur = waitForD2d(ws, (d) => d.request_id === id2 || d.id === id2 || d.event === "current_artwork" || d.event === "get_current_artwork");
      sendArt({ request: "get_current_artwork", id: id2, request_id: id2 });
      const current = await pCur;
      console.log(JSON.stringify({ artmode: artStatus.value, current: current.content_id, matte: current.matte_id }, null, 2));
    } else if (cmd === "list") {
      const id = crypto.randomUUID();
      const pList = waitForD2d(ws, (d) => d.event === "get_content_list");
      sendArt({ request: "get_content_list", category: "MY-C0002", id, request_id: id });
      const res = await pList;
      const list = typeof res.content_list === "string" ? JSON.parse(res.content_list) : res.content_list;
      const seen = new Set();
      const unique = [];
      for (const item of list) {
        if (seen.has(item.content_id)) {
          continue;
        }
        seen.add(item.content_id);
        unique.push({ content_id: item.content_id, image_date: item.image_date || null, matte_id: item.matte_id || null });
      }
      console.log(JSON.stringify(unique, null, 2));
    } else if (cmd === "select") {
      const contentId = rest[0];
      if (!contentId) {
        throw new Error("Missing content_id");
      }
      const id = crypto.randomUUID();
      const pSel = waitForD2d(ws, (d) => d.event === "image_selected");
      sendArt({ request: "select_image", request_id: id, id, content_id: contentId, show: true });
      const res = await pSel;
      console.log(JSON.stringify({ selected: res.content_id || contentId }));
    } else if (cmd === "delete") {
      const contentId = rest[0];
      if (!contentId) {
        throw new Error("Missing content_id");
      }
      const id = crypto.randomUUID();
      const pDel = waitForD2d(ws, (d) => d.event === "image_deleted");
      sendArt({ request: "delete_image_list", request_id: id, id, content_id_list: [{ content_id: contentId }] });
      await pDel;
      console.log(JSON.stringify({ deleted: contentId }));
    } else if (cmd === "upload") {
      const reqId = crypto.randomUUID();
      const connId = Math.floor(Math.random() * 0x7fffffff);
      const matte = flags.matte || "none";

      const pReady = waitForD2d(ws, (d) => d.event === "ready_to_use");
      sendArt({
        request: "send_image",
        file_type: "jpg",
        request_id: reqId,
        id: reqId,
        conn_info: { d2d_mode: "socket", connection_id: connId, id: reqId },
        image_date: formatImageDate(),
        matte_id: matte,
        portrait_matte_id: matte,
        file_size: imgBuf.length,
      });
      const ready = await pReady;
      const connInfo = typeof ready.conn_info === "string" ? JSON.parse(ready.conn_info) : ready.conn_info;

      const pAdded = waitForD2d(ws, (d) => d.event === "image_added", 30000);
      await uploadD2dSocket(connInfo, imgBuf);
      const added = await pAdded;

      let selected = false;
      if (!flags.noSelect) {
        const selId = crypto.randomUUID();
        const pSel = waitForD2d(ws, (d) => d.event === "image_selected");
        sendArt({ request: "select_image", request_id: selId, id: selId, content_id: added.content_id, show: true });
        await pSel;
        selected = true;
      }
      console.log(JSON.stringify({ content_id: added.content_id, selected, matte }));
    }
  } finally {
    ws.close();
    if (tempFile && !flags.keepTemp && fs.existsSync(tempFile)) {
      fs.unlinkSync(tempFile);
    }
  }
}

main().catch((err) => {
  console.error(err.message || err);
  process.exit(1);
});
