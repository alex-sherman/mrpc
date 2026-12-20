#pragma once

#ifndef _MRPC_H_
#define _MRPC_H_

#include <stdlib.h>
#include <string.h>
#include <json.h>
#include <WiFiUdp.h>
#include "message.h"
#include "service.h"
#include "path.h"
#include "uuid.h"
#include "amap.h"
#include "transport.h"
#include "result.h"
#include "mrpc_webserver.h"

#ifndef LED_BUILTIN
#define LED_BUILTIN 2
#endif

namespace MRPC {
    void init(int port = 50123, bool register_default_web_root = true);
    void poll();
    Json::Object &settings();
    void save_settings();
    void reset_settings();
    void set_hostname(const char* hostname);
    bool is_connected();
    IPAddress local_ip();
    MRPCWebServer &web_server();

    class UDPTransport;
    class Service;
    class Routing;
    class UUID;

    Service &create_service(const char* name, ServiceMethod method);
    Publisher &create_publisher(const char *name, PublisherMethod method, const char *path, unsigned int interval);
    void on_recv(Json::Object&, UDPEndpoint);
    Result *rpc(const char* path, Json::Value value = Json::Value());
    void wait();

    UUID &guid();

    class RequestCache {
    private:
        static constexpr int N = 4;
        static constexpr size_t MAX_REPLY_LEN = 192;
        struct Entry {
            int id = 0;
            size_t reply_len = 0;
            char reply[MAX_REPLY_LEN] = {0};
        };
        int offset = 0;
        Entry entries[N];
    public:
        unsigned long recv_millis = 0;
        bool already_responded(int id) const {
            for (int i = 0; i < N; i++) {
                if (entries[i].id == id) return true;
            }
            return false;
        }
        const char *cached_reply(int id, size_t &out_len) const {
            for (int i = 0; i < N; i++) {
                if (entries[i].id == id) {
                    if (entries[i].reply_len > 0) {
                        out_len = entries[i].reply_len;
                        return entries[i].reply;
                    }
                    return nullptr;
                }
            }
            return nullptr;
        }
        void add_response(int id, const char *reply_buf = nullptr, size_t reply_len = 0) {
            Entry &e = entries[offset];
            e.id = id;
            if (reply_buf && reply_len > 0 && reply_len <= MAX_REPLY_LEN) {
                memcpy(e.reply, reply_buf, reply_len);
                e.reply_len = reply_len;
            } else {
                e.reply_len = 0;
            }
            offset = (offset + 1) % N;
            recv_millis = millis();
        }
        bool stale() const {
            return millis() - recv_millis > 2000;
        }
    };

    extern unsigned int led_indicator;
}

#endif //_MRPC_H_
