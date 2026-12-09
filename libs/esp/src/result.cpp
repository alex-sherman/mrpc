#include "mrpc.h"
#include "result.h"

using namespace MRPC;

void Result::add_pending_ip(IPAddress ip) {
    uint32_t raw = (uint32_t)ip;
    if (raw == 0 || raw == 0xFFFFFFFF) return;
    for (uint8_t i = 0; i < pending_count; i++) {
        if (pending_ips[i] == raw) return;
    }
    if (pending_count < MAX_PENDING_IPS) {
        pending_ips[pending_count++] = raw;
    }
}

void Result::mark_replied(IPAddress ip) {
    uint32_t raw = (uint32_t)ip;
    for (uint8_t i = 0; i < pending_count; i++) {
        if (pending_ips[i] == raw) {
            for (uint8_t j = i; j + 1 < pending_count; j++) {
                pending_ips[j] = pending_ips[j + 1];
            }
            pending_count--;
            break;
        }
    }
    pending_broadcast = false;

    if (pending_count == 0 && !pending_broadcast) {
        completed = true;
        retries_left = 0;
        if (packet_buf) {
            free(packet_buf);
            packet_buf = nullptr;
            packet_len = 0;
        }
    }
}

void Result::resolve(Json::Value value, bool ok, IPAddress from) {
    response_count++;
    success = success || ok;
    mark_replied(from);
    if (callback) {
        callback(value, ok, data);
    }
}

void Result::when(Callback cb, Json::Value user_data) {
    data = user_data;
    callback = cb;
}

void Result::cleanup() {
    if (packet_buf) {
        free(packet_buf);
        packet_buf = nullptr;
        packet_len = 0;
    }
    callback = nullptr;
    retries_left = 0;
    pending_count = 0;
    pending_broadcast = false;
}
