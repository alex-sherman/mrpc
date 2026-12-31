import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { pathToFileURL } from "node:url";
import qrcode from "qrcode-terminal";
import { WebSocketServer } from "ws";
import MRPC from "../src/mrpc.js";

export function parseProxyArgs(argv, defaults = {}) {
  const args = {
    enabled: process.env.MRPC_PROXY_ENABLED !== "0",
    host: defaults.host || process.env.MRPC_PROXY_HOST || process.env.HOST || "127.0.0.1",
    port: Number(defaults.port || process.env.MRPC_PROXY_PORT || process.env.PORT || 8080),
    apiKey: process.env.MRPC_API_KEY || "",
    tokenFile: defaults.tokenFile || process.env.MRPC_TOKEN_FILE || ".data/proxy-token",
    publicUrl: process.env.MRPC_PUBLIC_URL || "",
    rotateToken: false,
    showQr: process.env.MRPC_SHOW_QR === "1",
    qrOnly: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if ((arg === "--host" || arg === "--proxy-host") && argv[i + 1]) {
      args.host = argv[++i];
    } else if (arg.startsWith("--host=")) {
      args.host = arg.slice("--host=".length);
    } else if (arg.startsWith("--proxy-host=")) {
      args.host = arg.slice("--proxy-host=".length);
    } else if ((arg === "--port" || arg === "--proxy-port") && argv[i + 1]) {
      args.port = Number(argv[++i]);
    } else if (arg.startsWith("--port=")) {
      args.port = Number(arg.slice("--port=".length));
    } else if (arg.startsWith("--proxy-port=")) {
      args.port = Number(arg.slice("--proxy-port=".length));
    } else if (arg === "--api-key" && argv[i + 1]) {
      args.apiKey = argv[++i];
    } else if (arg.startsWith("--api-key=")) {
      args.apiKey = arg.slice("--api-key=".length);
    } else if (arg === "--token-file" && argv[i + 1]) {
      args.tokenFile = argv[++i];
    } else if (arg.startsWith("--token-file=")) {
      args.tokenFile = arg.slice("--token-file=".length);
    } else if (arg === "--public-url" && argv[i + 1]) {
      args.publicUrl = argv[++i];
    } else if (arg.startsWith("--public-url=")) {
      args.publicUrl = arg.slice("--public-url=".length);
    } else if (arg === "--rotate-token") {
      args.rotateToken = true;
    } else if (arg === "--show-qr") {
      args.showQr = true;
    } else if (arg === "--qr-only") {
      args.showQr = true;
      args.qrOnly = true;
    } else if (arg === "--no-proxy") {
      args.enabled = false;
    }
  }
  return args;
}

export function loadOrCreateToken(tokenFile, { rotate = false } = {}) {
  const resolved = path.resolve(tokenFile);
  if (!rotate && fs.existsSync(resolved)) {
    const existing = fs.readFileSync(resolved, "utf8").trim();
    if (existing) {
      return { token: existing, created: false, path: resolved };
    }
  }
  const token = crypto.randomBytes(32).toString("base64url");
  fs.mkdirSync(path.dirname(resolved), { recursive: true });
  fs.writeFileSync(resolved, `${token}\n`, { mode: 0o600 });
  return { token, created: true, path: resolved };
}

export function buildQrPayload(token, publicUrl = "") {
  const payload = { token };
  if (publicUrl) {
    const trimmed = publicUrl.trim().replace(/\/+$/, "");
    const hasScheme = /^https?:\/\//i.test(trimmed);
    const parsed = new URL(hasScheme ? trimmed : `https://${trimmed}`);
    payload.https = parsed.protocol === "https:";
    payload.proxy_url = `${parsed.host}${parsed.pathname === "/" ? "" : parsed.pathname}`;
  }
  return JSON.stringify(payload);
}

export function printQr(token, publicUrl) {
  const payload = buildQrPayload(token, publicUrl);
  console.log("\nScan this QR code in Enlight (Preferences -> Scan Proxy QR):");
  qrcode.generate(payload, { small: true });
  if (!publicUrl) {
    console.log("Tip: pass --public-url=https://your-host to include the Proxy URL in the QR code.\n");
  }
}

function keysMatch(expected, actual) {
  const a = Buffer.from(expected);
  const b = Buffer.from(actual);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function extractToken(req, url) {
  const auth = req.headers.authorization;
  if (typeof auth === "string") {
    const match = auth.match(/^Bearer\s+(.+)$/i);
    if (match) {
      return match[1].trim();
    }
  }
  return url.searchParams.get("api_key") || "";
}

function sendJson(res, status, data) {
  res.writeHead(status, { "Content-Type": "application/json" });
  res.end(JSON.stringify(data));
}

function readBody(req, maxBytes = 64 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        reject(new Error("Payload too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

export function createProxyServer(mrpc, { apiKey = "", matterBridge = null } = {}) {
  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, `http://${req.headers.host || "localhost"}`);

    if (req.method === "GET" && url.pathname === "/health") {
      sendJson(res, 200, { ok: true });
      return;
    }

    const isMatterRoute = matterBridge && url.pathname.startsWith("/api/matter/");
    const isRpcRoute = req.method === "POST" && url.pathname === "/api/rpc";
    if (!isRpcRoute && !isMatterRoute) {
      sendJson(res, 404, { error: "Not found" });
      return;
    }

    if (apiKey) {
      const provided = extractToken(req, url);
      if (!keysMatch(apiKey, provided)) {
        sendJson(res, 401, { error: "Unauthorized" });
        return;
      }
    }

    if (isMatterRoute) {
      try {
        if (req.method === "GET" && url.pathname === "/api/matter/devices") {
          sendJson(res, 200, matterBridge.listDevices());
          return;
        }
        if (req.method === "GET" && url.pathname === "/api/matter/history") {
          const result = matterBridge.readHistory({
            key: url.searchParams.get("key") || null,
            alias: url.searchParams.get("alias") || null,
            metric: url.searchParams.get("metric") || null,
            since: url.searchParams.get("since") || null,
            limit: url.searchParams.get("limit") || 500,
          });
          sendJson(res, 200, result);
          return;
        }
        if (req.method === "POST" && url.pathname === "/api/matter/pair") {
          const body = JSON.parse(await readBody(req));
          const result = await matterBridge.pair(body || {});
          sendJson(res, 200, result);
          return;
        }
        if (req.method === "POST" && url.pathname === "/api/matter/alias") {
          const body = JSON.parse(await readBody(req));
          const result = matterBridge.setAlias(body?.key, body?.aliases ?? body?.alias);
          sendJson(res, 200, result);
          return;
        }
        if (req.method === "POST" && url.pathname === "/api/matter/unpair") {
          const body = JSON.parse(await readBody(req));
          const result = await matterBridge.unpair(body?.nodeId);
          sendJson(res, 200, result);
          return;
        }
        sendJson(res, 404, { error: "Not found" });
      } catch (err) {
        const message = err instanceof Error ? err.message : String(err);
        sendJson(res, 400, { error: message });
      }
      return;
    }

    let payload;
    try {
      payload = JSON.parse(await readBody(req));
    } catch (err) {
      sendJson(res, 400, { error: err.message || "Invalid JSON" });
      return;
    }

    if (!payload || typeof payload.path !== "string" || !payload.path) {
      sendJson(res, 400, { error: "Missing 'path' string" });
      return;
    }

    try {
      const result = await mrpc.call(payload.path, payload.value);
      sendJson(res, 200, result ?? null);
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      const status = message === "retries exceeded" ? 504 : 500;
      sendJson(res, status, { error: message });
    }
  });

  const wss = new WebSocketServer({ noServer: true });

  wss.on("connection", (ws) => {
    ws.on("message", (data) => {
      let payload;
      try {
        payload = JSON.parse(data.toString("utf8"));
      } catch (err) {
        if (ws.readyState === ws.OPEN) {
          ws.send(JSON.stringify({ error: err.message || "Invalid JSON" }));
        }
        return;
      }

      if (!payload || typeof payload.path !== "string" || !payload.path) {
        if (ws.readyState === ws.OPEN) {
          ws.send(JSON.stringify({ id: payload?.id, error: "Missing 'path' string" }));
        }
        return;
      }

      let sentAny = false;
      mrpc.call(payload.path, payload.value, (frame) => {
        sentAny = true;
        if (ws.readyState === ws.OPEN) {
          const msg = frame.error !== undefined
            ? { id: payload.id, error: frame.error }
            : { id: payload.id, result: frame.result ?? null };
          ws.send(JSON.stringify(msg));
        }
      }).catch((err) => {
        if (!sentAny && ws.readyState === ws.OPEN) {
          const message = err instanceof Error ? err.message : String(err);
          ws.send(JSON.stringify({ id: payload.id, error: message }));
        }
      });
    });
  });

  server.on("upgrade", (req, socket, head) => {
    const url = new URL(req.url, `http://${req.headers.host || "localhost"}`);
    if (url.pathname !== "/api/ws") {
      socket.write("HTTP/1.1 404 Not Found\r\n\r\n");
      socket.destroy();
      return;
    }
    if (apiKey) {
      const provided = extractToken(req, url);
      if (!keysMatch(apiKey, provided)) {
        socket.write("HTTP/1.1 401 Unauthorized\r\n\r\n");
        socket.destroy();
        return;
      }
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      wss.emit("connection", ws, req);
    });
  });

  server.on("close", () => {
    wss.close();
  });

  return server;
}

export function startProxy(mrpc, opts) {
  let apiKey = opts.apiKey;
  let tokenSource = "env/arg";
  if (!apiKey) {
    const loaded = loadOrCreateToken(opts.tokenFile, { rotate: opts.rotateToken });
    apiKey = loaded.token;
    tokenSource = loaded.created ? `generated (${loaded.path})` : `loaded (${loaded.path})`;
  }

  if (opts.showQr) {
    printQr(apiKey, opts.publicUrl);
  }
  if (opts.qrOnly) {
    return null;
  }

  const server = createProxyServer(mrpc, { apiKey, matterBridge: opts.matterBridge || null });
  server.listen(opts.port, opts.host, () => {
    console.log(`MRPC proxy listening on http://${opts.host}:${opts.port} (/api/rpc, /api/ws) [bearer auth: ${tokenSource}]`);
  });
  return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const opts = parseProxyArgs(process.argv.slice(2));
  if (opts.qrOnly) {
    startProxy(null, opts);
    process.exit(0);
  }

  const mrpc = new MRPC();
  const server = startProxy(mrpc, opts);

  const shutdown = () => {
    server.close(() => {
      mrpc.close();
      process.exit(0);
    });
  };

  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}
