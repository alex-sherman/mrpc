#pragma once
#include "json.h"
#include <IPAddress.h>
#include <functional>

namespace MRPC {
    typedef std::function<void(Json::Value, bool, Json::Value)> Callback;
    class Result {
        
    public:
        static constexpr uint8_t MAX_PENDING_IPS = 4;

        Result() { timestamp = millis(); }
        unsigned long timestamp = 0;
        bool stale() { return (millis() - timestamp) > 3000; }
        void resolve(Json::Value, bool success, IPAddress from = IPAddress(0, 0, 0, 0));
        void when(Callback callback, Json::Value data = Json::Value());
        void cleanup();
        void add_pending_ip(IPAddress ip);
        void mark_replied(IPAddress ip);

        Callback callback = nullptr;
        bool completed = false;
        bool success = false;
        Json::Value data;
        char *packet_buf = nullptr;
        size_t packet_len = 0;
        char path[64] = {0};
        bool pending_broadcast = false;
        uint32_t pending_ips[MAX_PENDING_IPS] = {0};
        uint8_t pending_count = 0;
        uint8_t response_count = 0;
        uint8_t retries_left = 0;
        unsigned long last_sent = 0;
    };
}