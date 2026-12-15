import crypto from "crypto";
import { createSocket } from "node:dgram";

export default class MRPC {
  constructor() {
    this.id = crypto.randomUUID();
    this.server = createSocket("udp4");
    this.server.on("message", this.onRecv.bind(this));
    this.server.bind({ port: 50123, reuseAddr: true }, () => { this.server.setBroadcast(true); });
    this.rpcId = 0;
    this.pending = {};
    this.pathCache = {};
  }

  close() {
    this.server.close();
  }

  onRecv(msg, rinfo) {
    try {
      const obj = JSON.parse(msg);
      if (obj.dst !== this.id) return;
      if (!(obj.id in this.pending)) return;
      const rpc = this.pending[obj.id];
      const src = obj.src || rinfo.address;

      if (!(rpc.dst in this.pathCache)) {
        this.pathCache[rpc.dst] = new Map();
      }
      this.pathCache[rpc.dst].set(src, rinfo.address);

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
    } catch (error) {
      console.error("Error parsing JSON:", error);
    }
  }

  call(dst, value, onResponse = null) {
    const rpcId = (this.rpcId += 1);
    const payload = JSON.stringify({ src: this.id, id: rpcId, dst, value });
    const remaining = new Map(this.pathCache[dst]);
    const responses = new Map();
    const respondedSrcs = new Set();
    const rpc = { dst, remaining, responses, respondedSrcs, onResponse, gotAny: false };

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
          for (const staleSrc of remaining.keys()) {
            cached.delete(staleSrc);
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
