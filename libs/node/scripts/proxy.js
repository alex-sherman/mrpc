import crypto from "node:crypto";
import http from "node:http";
import { pathToFileURL } from "node:url";
import { WebSocketServer } from "ws";
import MRPC from "../src/mrpc.js";

function parseArgs(argv) {
  const args = {
    host: process.env.HOST || "127.0.0.1",
    port: Number(process.env.PORT || 8080),
    apiKey: process.env.MRPC_API_KEY || "",
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--host" && argv[i + 1]) {
      args.host = argv[++i];
    } else if (arg.startsWith("--host=")) {
      args.host = arg.slice("--host=".length);
    } else if (arg === "--port" && argv[i + 1]) {
      args.port = Number(argv[++i]);
    } else if (arg.startsWith("--port=")) {
      args.port = Number(arg.slice("--port=".length));
    } else if (arg === "--api-key" && argv[i + 1]) {
      args.apiKey = argv[++i];
    } else if (arg.startsWith("--api-key=")) {
      args.apiKey = arg.slice("--api-key=".length);
    }
  }
  return args;
}

function keysMatch(expected, actual) {
  const a = Buffer.from(expected);
  const b = Buffer.from(actual);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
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

export function createProxyServer(mrpc, { apiKey = "" } = {}) {
  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, `http://${req.headers.host || "localhost"}`);

    if (req.method === "GET" && url.pathname === "/health") {
      sendJson(res, 200, { ok: true });
      return;
    }

    if (req.method !== "POST" || url.pathname !== "/api/rpc") {
      sendJson(res, 404, { error: "Not found" });
      return;
    }

    if (apiKey) {
      const provided = url.searchParams.get("api_key") || "";
      if (!keysMatch(apiKey, provided)) {
        sendJson(res, 401, { error: "Unauthorized" });
        return;
      }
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
      const provided = url.searchParams.get("api_key") || "";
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

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const { host, port, apiKey } = parseArgs(process.argv.slice(2));
  const mrpc = new MRPC();
  const server = createProxyServer(mrpc, { apiKey });

  server.listen(port, host, () => {
    console.log(`MRPC proxy listening on http://${host}:${port} (/api/rpc, /api/ws)${apiKey ? " (API key enabled)" : ""}`);
  });

  const shutdown = () => {
    server.close(() => {
      mrpc.close();
      process.exit(0);
    });
  };

  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}
