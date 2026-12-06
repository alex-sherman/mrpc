#pragma once
#include "json.h"
#include <functional>

namespace MRPC {
    typedef std::function<void(Json::Value, bool, Json::Value)> Callback;
    class Result {
        
    public:
        Result() { timestamp = millis(); }
        long timestamp = 0;
        bool stale() { return (millis() - timestamp) > 3000; }
        void resolve(Json::Value, bool success);
        void when(Callback callback, Json::Value data = Json::Value());
        void cleanup();
        Callback callback = nullptr;
        bool completed = false;
        bool success = false;
        Json::Value data;
        char *packet_buf = nullptr;
        size_t packet_len = 0;
        uint8_t retries_left = 0;
        unsigned long last_sent = 0;
    };
}