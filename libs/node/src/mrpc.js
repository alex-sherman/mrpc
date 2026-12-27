import crypto from "crypto";
import { createSocket } from "node:dgram";

const DEDUP_TTL_MS = 3000;
const EVICT_MISS_THRESHOLD = 10;
const EVICT_MIN_AGE_MS = 10 * 60 * 1000;

export default class MRPC {
  constructor() {
    this.id = crypto.randomUUID();
    this.server = createSocket("udp4");
    this.server.on("message", this.onRecv.bind(this));
    this.server.bind({ port: 50123, reuseAddr: true }, () => { this.server.setBroadcast(true); });
    this.rpcId = 0;
    this.pending = {};
    this.pathCache = {};
    this.nodes = new Map();
    this.recentRequests = new Map();
  }

  close() {
    this.server.close();
  }

  registerNode({ uuid, aliases = [], services = {} }) {
    const id = uuid || crypto.randomUUID();
    const node = {
      uuid: id,
      aliases: Array.isArray(aliases) ? aliases.filter(Boolean) : [aliases].filter(Boolean),
      services: { ...services },
    };
    this.nodes.set(id, node);
    return node;
  }

  unregisterNode(uuid) {
    this.nodes.delete(uuid);
  }

  matchLocalNodes(dst) {
    if (typeof dst !== "string") {
      return [];
    }
    const dot = dst.indexOf(".");
    if (dot <= 0 || dot === dst.length - 1) {
      return [];
    }
    const target = dst.slice(0, dot);
    const service = dst.slice(dot + 1);
    const matches = [];
    for (const node of this.nodes.values()) {
      const nameMatches = target === "*" || target === node.uuid || node.aliases.includes(target);
      if (!nameMatches) {
        continue;
      }
      if (service === "info") {
        matches.push({
          node,
          handler: () => ({
            uuid: node.uuid,
            aliases: node.aliases,
            services: Object.keys(node.services),
          }),
        });
      } else if (typeof node.services[service] === "function") {
        matches.push({ node, handler: node.services[service] });
      }
    }
    return matches;
  }

  invokeLocal(node, handler, value, dedupKey = null) {
    if (dedupKey) {
      const existing = this.recentRequests.get(dedupKey);
      if (existing) {
        return existing;
      }
    }
    const promise = Promise.resolve()
      .then(() => handler(value === undefined ? null : value))
      .then(
        (result) => ({ result: result === undefined ? null : result }),
        (err) => {
          console.error(`Local node ${node.uuid} error:`, err);
          return { error: err instanceof Error ? err.message : String(err) };
        }
      );
    if (dedupKey) {
      this.recentRequests.set(dedupKey, promise);
      setTimeout(() => this.recentRequests.delete(dedupKey), DEDUP_TTL_MS).unref();
    }
    return promise;
  }

  onRecv(msg, rinfo) {
    try {
      const obj = JSON.parse(msg);
      if (obj.dst === this.id) {
        if (!(obj.id in this.pending)) return;
        const rpc = this.pending[obj.id];
        const src = obj.src || rinfo.address;

        if (!(rpc.dst in this.pathCache)) {
          this.pathCache[rpc.dst] = new Map();
        }
        this.pathCache[rpc.dst].set(src, { ip: rinfo.address, lastSeen: Date.now(), misses: 0 });

        rpc.gotAny = true;
        rpc.remaining.delete(src);
        const isNewResponder = !rpc.respondedSrcs.has(src);
        rpc.respondedSrcs.add(src);
        if (obj.error === undefined) {
          rpc.responses.set(src, obj.result);
          if (isNewResponder && rpc.onResponse) {
            rpc.onResponse({ result: obj.result, src });
          }
        } else {
          rpc.lastError = obj.error;
          if (isNewResponder && rpc.onResponse) {
            rpc.onResponse({ error: obj.error, src });
          }
        }

        if (rpc.resolve && rpc.remaining.size === 0) {
          if (rpc.responses.size > 0) {
            rpc.resolve(Array.from(rpc.responses.values()));
            delete rpc.resolve;
            delete rpc.reject;
          } else if (rpc.lastError !== undefined) {
            rpc.reject(new Error(String(rpc.lastError)));
            delete rpc.resolve;
            delete rpc.reject;
          }
        }
        return;
      }

      // Incoming MRPC request addressed to one or more locally hosted virtual nodes.
      if (
        obj.src &&
        obj.src !== this.id &&
        obj.result === undefined &&
        obj.error === undefined &&
        typeof obj.dst === "string"
      ) {
        const matches = this.matchLocalNodes(obj.dst);
        for (const { node, handler } of matches) {
          const dedupKey = `${obj.src}:${obj.id}:${node.uuid}`;
          this.invokeLocal(node, handler, obj.value, dedupKey).then((outcome) => {
            const reply = { id: obj.id, src: node.uuid, dst: obj.src, ...outcome };
            this.server.send(JSON.stringify(reply), rinfo.port, rinfo.address);
          });
        }
      }
    } catch (error) {
      console.error("Error parsing JSON:", error);
    }
  }

  call(dst, value, onResponse = null) {
    const localMatches = this.matchLocalNodes(dst);
    const isWildcard = typeof dst === "string" && dst.startsWith("*.");

    // Fast path: non-wildcard call handled by locally registered virtual node(s).
    if (localMatches.length > 0 && !isWildcard) {
      return Promise.all(
        localMatches.map(({ node, handler }) =>
          this.invokeLocal(node, handler, value).then((outcome) => {
            if (onResponse) {
              onResponse({ ...outcome, src: node.uuid });
            }
            return outcome;
          })
        )
      ).then((outcomes) => {
        const ok = outcomes.filter((o) => o.error === undefined).map((o) => o.result);
        if (ok.length > 0) {
          return ok;
        }
        throw new Error(String(outcomes[0]?.error ?? "local node error"));
      });
    }

    const rpcId = (this.rpcId += 1);
    const callStartedAt = Date.now();
    const payload = JSON.stringify({ src: this.id, id: rpcId, dst, value });
    const remaining = new Map();
    if (this.pathCache[dst]) {
      for (const [src, entry] of this.pathCache[dst].entries()) {
        remaining.set(src, entry.ip);
      }
    }
    const responses = new Map();
    const respondedSrcs = new Set();
    const rpc = { dst, remaining, responses, respondedSrcs, onResponse, gotAny: false };

    for (const { node, handler } of localMatches) {
      this.invokeLocal(node, handler, value).then((outcome) => {
        if (respondedSrcs.has(node.uuid)) {
          return;
        }
        respondedSrcs.add(node.uuid);
        if (outcome.error === undefined) {
          responses.set(node.uuid, outcome.result);
          if (onResponse) {
            onResponse({ result: outcome.result, src: node.uuid });
          }
        } else {
          rpc.lastError = outcome.error;
          if (onResponse) {
            onResponse({ error: outcome.error, src: node.uuid });
          }
        }
      });
    }

    const send = (includeBroadcast) => {
      const targets = new Set(remaining.values());
      if (includeBroadcast) {
        targets.add("192.168.1.255");
      }
      targets.forEach((addr) => this.server.send(payload, 50123, addr));
    };

    const promise = new Promise((resolve, reject) => {
      rpc.resolve = resolve;
      rpc.reject = reject;
      this.pending[rpcId] = rpc;

      send(true);

      const scheduleRetry = () =>
        setTimeout(() => {
          if (!(rpcId in this.pending)) return;
          if (rpc.gotAny && remaining.size === 0) return;
          send(!rpc.gotAny);
          scheduleRetry();
        }, 100);
      scheduleRetry();

      setTimeout(() => {
        if (!(rpcId in this.pending)) return;
        const cached = this.pathCache[dst];
        if (cached) {
          const now = Date.now();
          for (const staleSrc of remaining.keys()) {
            const entry = cached.get(staleSrc);
            if (!entry || entry.lastSeen >= callStartedAt) {
              continue;
            }
            entry.misses += 1;
            if (entry.misses >= EVICT_MISS_THRESHOLD && now - entry.lastSeen >= EVICT_MIN_AGE_MS) {
              cached.delete(staleSrc);
            }
          }
        }
        if (rpc.resolve) {
          if (responses.size > 0) {
            rpc.resolve(Array.from(responses.values()));
          } else if (rpc.lastError !== undefined) {
            rpc.reject(new Error(String(rpc.lastError)));
          } else {
            rpc.reject(new Error("retries exceeded"));
          }
          delete rpc.resolve;
          delete rpc.reject;
        }
        delete this.pending[rpcId];
      }, 1000);
    });
    return promise;
  }
}
