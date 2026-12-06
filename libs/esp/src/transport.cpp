#include "mrpc.h"
#include "mrpc_wifi.h"
#include <stdlib.h>
#include <string.h>
#include <json.h>
#include <Arduino.h>

#ifdef ARDUINO_ARCH_ESP8266
#include <ESP8266WiFi.h>
#endif
#ifdef ARDUINO_ARCH_ESP32
#include <WiFi.h>
#endif

using namespace MRPC;

bool UDPTransport::poll() {
    bool ret = true;
    struct UDPEndpoint from;
    for(int i = 0; i < 5 && ret; i++) {
        Json::Value msg = recv(&from);
        if(!msg.isObject() || !Message::is_valid(msg.asObject()))
            ret = false;
        else {
            if(strcmp(msg.asObject()["src"].asString(), MRPC::guid().chars)) {

                if(Message::is_valid(msg.asObject())) {
                    strncpy(last_sender.key, msg.asObject()["src"].asString(), sizeof(last_sender.key) - 1);
                    last_sender.key[sizeof(last_sender.key) - 1] = 0;
                    last_sender.value = from;
                }

                MRPC::on_recv(msg.asObject(), from);
            }
        }
        msg.free_parsed();
        yield();
    }
    return ret;
}

UDPTransport::UDPTransport()
: UDPTransport(0) {
}

UDPTransport::UDPTransport(int local_port) {
    udp.begin(local_port);
    remote_port = local_port;
    broadcast.ip = IPAddress(255, 255, 255, 255);
    broadcast.port = remote_port;
}

void UDPTransport::senddst_raw(const char* data, size_t len, struct UDPEndpoint *address) {
    if (!data || len == 0 || !address) return;
    udp.beginPacket(address->ip, address->port);
    udp.write((const uint8_t*)data, len);
    udp.endPacket();
}

void UDPTransport::senddst(Json::Object &msg, struct UDPEndpoint *address) {
    int measured = Json::measure(msg);
    if (measured <= 0) return;
    size_t len = (size_t)measured;
    char *buffer = (char*)malloc(len + 1);
    if (!buffer) return;
    int written = Json::dump(msg, buffer, len + 1);
    if (written > 0) {
        senddst_raw(buffer, (size_t)written, address);
    }
    free(buffer);
}

void UDPTransport::send_raw(const char* data, size_t len) {
    bool sent = false;
    IPAddress sta_bcast(0, 0, 0, 0);
    if (WiFi.status() == WL_CONNECTED) {
        sta_bcast = MRPCWifi::client_broadcast();
        if ((uint32_t)sta_bcast == 0 || (uint32_t)sta_bcast == 0xFFFFFFFF) {
            sta_bcast = IPAddress(255, 255, 255, 255);
        }
        struct UDPEndpoint ep{sta_bcast, remote_port};
        senddst_raw(data, len, &ep);
        sent = true;
    }
    if ((WiFi.getMode() & WIFI_AP) != 0) {
        IPAddress ap_bcast = MRPCWifi::ap_broadcast();
        if ((uint32_t)ap_bcast != 0 && ap_bcast != sta_bcast) {
            struct UDPEndpoint ep{ap_bcast, remote_port};
            senddst_raw(data, len, &ep);
            sent = true;
        }
    }
    if (!sent) {
        struct UDPEndpoint ep{IPAddress(255, 255, 255, 255), remote_port};
        senddst_raw(data, len, &ep);
    }
}

void UDPTransport::send(Json::Object &msg) {
    if (strcmp(msg["dst"].asString(), last_sender.key) == 0) {
        senddst(msg, &last_sender.value);
        return;
    }
    int measured = Json::measure(msg);
    if (measured <= 0) return;
    size_t len = (size_t)measured;
    char *buffer = (char*)malloc(len + 1);
    if (!buffer) return;
    int written = Json::dump(msg, buffer, len + 1);
    if (written > 0) {
        send_raw(buffer, (size_t)written);
    }
    free(buffer);
}

Json::Value UDPTransport::recv(UDPEndpoint *from) {
    Json::Value output;
    int cb = udp.parsePacket();
    char buffer[1024];
    if(cb > 0) {
        int n = udp.read(buffer, sizeof(buffer) - 1);
        if (cb >= (int)sizeof(buffer)) {
#if defined(ARDUINO_ARCH_ESP32) && defined(ESP_ARDUINO_VERSION_MAJOR) && (ESP_ARDUINO_VERSION_MAJOR >= 3)
            udp.clear();
#else
            udp.flush();
#endif
        }
        if (n <= 0) return output;
        from->ip = udp.remoteIP();
        from->port = udp.remotePort();
        buffer[n] = 0;
        Json::Value read = Json::parse(buffer);
        if(!read.isObject()) {
            read.free_parsed();
            return output;
        }

        output = read.asObject();
    }
    return output;
}
