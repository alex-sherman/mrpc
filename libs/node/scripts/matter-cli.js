import fs from "node:fs";
import path from "node:path";

const host = process.env.MRPC_PROXY_HOST || process.env.HOST || "127.0.0.1";
const port = Number(process.env.MRPC_PROXY_PORT || process.env.PORT || 8080);
const tokenFile = path.resolve(process.env.MRPC_TOKEN_FILE || ".data/proxy-token");
const baseUrl = `http://${host}:${port}`;

function getToken() {
  if (process.env.MRPC_API_KEY) {
    return process.env.MRPC_API_KEY;
  }
  if (fs.existsSync(tokenFile)) {
    return fs.readFileSync(tokenFile, "utf8").trim();
  }
  throw new Error(`No bearer token found at ${tokenFile} (or MRPC_API_KEY)`);
}

async function api(method, route, body = null) {
  const token = getToken();
  const res = await fetch(`${baseUrl}${route}`, {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(body ? { "Content-Type": "application/json" } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json;
  try {
    json = JSON.parse(text);
  } catch {
    json = { raw: text };
  }
  if (!res.ok) {
    throw new Error(`${res.status} ${res.statusText}: ${json.error || text}`);
  }
  return json;
}

const [cmd, ...rest] = process.argv.slice(2);

if (cmd === "devices") {
  const devices = await api("GET", "/api/matter/devices");
  if (devices.length === 0) {
    console.log("No Matter devices paired yet.");
  } else {
    console.log(JSON.stringify(devices, null, 2));
  }
} else if (cmd === "pair") {
  let pairingCode = "";
  let alias = null;
  let pin = null;
  let timeoutSeconds = 60;
  for (let i = 0; i < rest.length; i++) {
    const arg = rest[i];
    if (arg === "--alias" && rest[i + 1]) {
      alias = rest[++i];
    } else if (arg.startsWith("--alias=")) {
      alias = arg.slice("--alias=".length);
    } else if (arg === "--pin" && rest[i + 1]) {
      pin = rest[++i];
    } else if (arg.startsWith("--pin=")) {
      pin = arg.slice("--pin=".length);
    } else if (arg === "--timeout" && rest[i + 1]) {
      timeoutSeconds = Number(rest[++i]);
    } else if (arg.startsWith("--timeout=")) {
      timeoutSeconds = Number(arg.slice("--timeout=".length));
    } else if (!arg.startsWith("--") && !pairingCode) {
      pairingCode = arg;
    }
  }
  if (!pairingCode) {
    console.error("Usage: npm run matter-pair -- <pairing-code> [--alias BackDoor] [--pin 1234] [--timeout 60]");
    process.exit(1);
  }
  console.log(`Commissioning Matter device (${pairingCode})...`);
  const result = await api("POST", "/api/matter/pair", { pairingCode, alias, pin, timeoutSeconds });
  console.log(JSON.stringify(result, null, 2));
} else if (cmd === "alias") {
  const [key, ...aliases] = rest;
  if (!key || aliases.length === 0) {
    console.error("Usage: node scripts/matter-cli.js alias <nodeId:endpoint> <alias1> [alias2...]");
    process.exit(1);
  }
  const result = await api("POST", "/api/matter/alias", { key, aliases });
  console.log(JSON.stringify(result, null, 2));
} else if (cmd === "unpair") {
  const [nodeId] = rest;
  if (!nodeId) {
    console.error("Usage: node scripts/matter-cli.js unpair <nodeId>");
    process.exit(1);
  }
  const result = await api("POST", "/api/matter/unpair", { nodeId });
  console.log(JSON.stringify(result, null, 2));
} else {
  console.error("Usage: matter-cli.js <devices|pair|alias|unpair> [args]");
  process.exit(1);
}
