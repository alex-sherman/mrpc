#include "mrpc.h"
#include <EEPROM.h>
#include "message.h"
#include "mrpc_wifi.h"
#ifdef ARDUINO_ARCH_ESP8266
#include <ESP8266WiFi.h>
#endif
#ifdef ARDUINO_ARCH_ESP32
#include <WiFi.h>
#endif

using namespace MRPC;

Json::Value doRPC(Path path, Json::Value value, bool &success);

namespace MRPC {
    unsigned int led_indicator = LED_BUILTIN;
}

struct PathCacheEntry {
    static constexpr uint8_t MAX_IPS = 4;
    static constexpr uint8_t EVICT_MISS_THRESHOLD = 10;
    static constexpr unsigned long EVICT_MIN_AGE_MS = 10UL * 60UL * 1000UL;

    struct Slot {
        uint32_t ip = 0;
        unsigned long last_seen = 0;
        uint8_t misses = 0;
    };

    Slot slots[MAX_IPS];
    uint8_t count = 0;

    void touch(IPAddress ip, unsigned long now) {
        uint32_t raw = (uint32_t)ip;
        if (raw == 0 || raw == 0xFFFFFFFF) return;
        for (uint8_t i = 0; i < count; i++) {
            if (slots[i].ip == raw) {
                slots[i].last_seen = now;
                slots[i].misses = 0;
                return;
            }
        }
        Slot s{raw, now, 0};
        if (count < MAX_IPS) {
            slots[count++] = s;
        } else {
            uint8_t victim = 0;
            for (uint8_t i = 1; i < MAX_IPS; i++) {
                if ((long)(slots[i].last_seen - slots[victim].last_seen) < 0) {
                    victim = i;
                }
            }
            slots[victim] = s;
        }
    }

    void record_miss(uint32_t raw, unsigned long req_timestamp, unsigned long now) {
        for (uint8_t i = 0; i < count; i++) {
            if (slots[i].ip == raw) {
                if ((long)(slots[i].last_seen - req_timestamp) >= 0) {
                    return;
                }
                if (slots[i].misses < 255) {
                    slots[i].misses++;
                }
                if (slots[i].misses >= EVICT_MISS_THRESHOLD && (now - slots[i].last_seen) >= EVICT_MIN_AGE_MS) {
                    for (uint8_t j = i; j + 1 < count; j++) {
                        slots[j] = slots[j + 1];
                    }
                    count--;
                }
                return;
            }
        }
    }

    void clear() {
        count = 0;
    }
};

static MRPCWebServer webserver;
static AMap<Service*> services;
static AMap<Publisher *> publishers;
static MRPC::UDPTransport* transport = nullptr;
static AMap<Result*> results;
static AMap<RequestCache> responded;
static AMap<PathCacheEntry> path_cache;

static MRPCWifi mrpcWifi;
static Json::Object *eepromJSON = NULL;
static UUID *_guid = NULL;
int Message::id = 1;
static char eeprom_buffer[2048];

Json::Value reset_service(Json::Value &value, bool &success) {
    if(value.isBool() && value.asBool()) {
        reset_settings();
        ESP.restart();
        return true;
    }
    return false;
}

Json::Value uuid_service(Json::Value &value, bool &success) {
    return guid().chars;
}

Json::Value wifi_settings_service(Json::Value &value, bool &success) {
    success = false;
    if(value.isObject()) {
        settings()["wifi"].free_parsed();
        settings()["wifi"] = value.asObject().clone();
        success = true;
    }
    else if(value.isArray()) {
        success = true;
        settings()["wifi"].free_parsed();
        Json::Array &value_array = value.asArray();
        Json::Object &wifi = *new Json::Object();
        settings()["wifi"] = wifi;
        if(value_array.size() >= 1)
            wifi["ssid"] = value_array[0].asString();
        if(value_array.size() >= 2)
            wifi["password"] = value_array[1].asString();
        if(value_array.size() >= 3)
            wifi["mesh_ssid"] = value_array[2].asString();
        if(value_array.size() >= 4)
            wifi["mesh_password"] = value_array[3].asString();
    }
    else if(value.isNull()) {
        success = true;
        return settings()["wifi"].asObject().clone();
    }
    if(success) {
        save_settings();
        return settings()["wifi"].asObject().clone();
    }
    return "Invalid wifi setting value";
}

Json::Value alias_service(Json::Value &value, bool &success) {
    if(value.isNull() || value.isInvalid()) { return settings()["aliases"].asArray().clone(); }
    else if(value.isString()) {
        bool add = true;
        for(auto &alias : settings()["aliases"].asArray()) {
            if(alias.isString() && strcmp(alias.asString(), value.asString()) == 0) {
                add = false;
                break;
            }
        }
        if(add) {
            settings()["aliases"].asArray().append(value.asString());
            save_settings();
        }
    }
    else if(value.isArray()) { settings()["aliases"].free_parsed(); settings()["aliases"] = value.asArray().clone(); save_settings(); }
    else { success = false; return "Argument must be either null, string, or [string,]"; }
    return true;
}

Json::Value info_service(Json::Value &value, bool &success) {
    Json::Object &output = *new Json::Object();
    output["uuid"] = guid().chars;
    output["ip"] = mrpcWifi.localIP().toString();
    output["aliases"] = settings()["aliases"].asArray().clone();
    output["services"] = new Json::Array();
    for(auto &service : services) {
        output["services"].asArray().append(service.key);
    }
    output["ap_active"] = (bool)((WiFi.getMode() & WIFI_AP) != 0);
    Json::Object &cache = *new Json::Object();
    for(auto &kvp : path_cache) {
        if(!kvp.valid) continue;
        Json::Array &ips = *new Json::Array();
        for(uint8_t i = 0; i < kvp.value.count; i++) {
            ips.append(IPAddress(kvp.value.slots[i].ip).toString());
        }
        cache[kvp.key] = ips;
    }
    output["path_cache"] = cache;
    return output;
}

UUID &MRPC::guid() {
    if(_guid == NULL) {
        if(!settings()["uuid"].isString() || !UUID::is(settings()["uuid"].asString())) {
            settings()["uuid"] = UUID().chars;
            save_settings();
        }
        _guid = new UUID(settings()["uuid"].asString());
    }
    return *_guid;
}

void MRPC::set_hostname(const char* hostname) {
    mrpcWifi.setHostname(hostname);
}

bool MRPC::is_connected() {
    return mrpcWifi.isConnected();
}

IPAddress MRPC::local_ip() {
    return mrpcWifi.localIP();
}

MRPCWebServer &MRPC::web_server() {
    return webserver;
}

void MRPC::init(int port, bool register_default_web_root) {
    EEPROM.begin(sizeof(eeprom_buffer));
    if (settings()["aliases"].isArray() && settings()["aliases"].asArray().size() > 0) {
        Json::Value &first = settings()["aliases"].asArray()[0];
        if (first.isString() && strlen(first.asString()) > 0) {
            mrpcWifi.setHostname(first.asString());
        }
    }
    mrpcWifi.init();
    Serial.println();
    webserver.init(register_default_web_root);
    transport = new UDPTransport(port);
    Message::id = 1;
    if(!settings()["aliases"].isArray())
        settings()["aliases"] = new Json::Array();
    Serial.print("Device UUID: ");
    Serial.println(guid().chars);
    create_service("uuid", &uuid_service);
    create_service("alias", &alias_service);
    create_service("reset", &reset_service);
    create_service("wifi", &wifi_settings_service);
    create_service("info", &info_service);
    if(!settings()["wifi"].isObject()) {
        Serial.println("Couldn't find WiFi settings");
        settings()["wifi"] = *(new Json::Object());
        Json::println(settings(), Serial);
    }
    Serial.print("IP address: ");
    Serial.println(mrpcWifi.localIP());
}

static String inputString = "";
static boolean stringComplete = false;
void handleSerialRPC() {
    while (Serial.available()) {
        char inChar = (char)Serial.read();
        inputString += inChar;
        if (inChar == '\n')
            stringComplete = true;
    }
    if(stringComplete) {
        String pathString = "*.";
        String valueString = "";
        int i = 0;
        for(; i < (int)inputString.length() && inputString[i] != '\n'; i++) {
            if(inputString[i] == '(')
                break;
            if(inputString[i] != '\r')
                pathString += inputString[i];
        }
        i++;
        for(; i < (int)inputString.length() && inputString[i] != '\n'; i++) {
            if(inputString[i] == ')')
                break;
            valueString += inputString[i];
        }
        Path path = Path(pathString.c_str());
        Json::Value value = Json::parse(valueString.c_str());
        bool success = true;
        Json::Value result = doRPC(path, value, success);
        Json::println(result, Serial);
        value.free_parsed();
        result.free_parsed();

        inputString = "";
        stringComplete = false;
    }
}

void MRPC::poll() {
    handleSerialRPC();
    webserver.poll();
    mrpcWifi.poll();

    unsigned long now = millis();
    for(auto &kvp : results) {
        if(!kvp.valid) continue;
        Result *res = kvp.value;
        if(!res) {
            kvp.valid = false;
            continue;
        }
        if(res->stale()) {
            if (res->pending_count > 0 && res->path[0] != 0) {
                PathCacheEntry *entry = path_cache.get(res->path);
                if (entry) {
                    for (uint8_t i = 0; i < res->pending_count; i++) {
                        entry->record_miss(res->pending_ips[i], res->timestamp, now);
                    }
                }
            }
            kvp.valid = false;
            res->cleanup();
            res->data.free_parsed();
            delete res;
            kvp.value = nullptr;
        } else if (!res->completed && res->retries_left > 0 && res->packet_buf && (now - res->last_sent >= 250)) {
            for (uint8_t i = 0; i < res->pending_count; i++) {
                struct UDPEndpoint ep{IPAddress(res->pending_ips[i]), transport->remote_port};
                transport->senddst_raw(res->packet_buf, res->packet_len, &ep);
            }
            if (res->pending_count == 0 && res->pending_broadcast) {
                transport->send_raw(res->packet_buf, res->packet_len);
            }
            res->retries_left--;
            res->last_sent = now;
        }
    }

    for(auto &kvp : responded) {
        if(kvp.valid && kvp.value.stale()) {
            kvp.valid = false;
        }
    }

    transport->poll();
    unsigned long time = millis();
    for (auto const& it : publishers)
    {
        Publisher *publisher = it.value;
        if(publisher->interval == 0) continue;
        if(time - publisher->last_called > publisher->interval) {
            publisher->last_called = time;
            Json::Value result = publisher->method();
            rpc(publisher->path, result);
            result.free_parsed();
        }
    }
}

void eeprom_read_string(int ee, char *dst, size_t length)
{
    byte* p = (byte*)(void*)dst;
    unsigned int i;
    for (i = 0; i < length; i++) {
        byte r = EEPROM.read(ee++);
        *p++ = r;
        if(r == 0 || r == 0xFF) {
            *(p - 1) = 0;
            break;
        }
    }
    for(; i < length; i++)
        *p++ = 0;
    if (length > 0) dst[length - 1] = 0;
}

Json::Object &MRPC::settings() {
    if(eepromJSON == NULL) {
        eeprom_read_string(0, eeprom_buffer, sizeof(eeprom_buffer));
        Json::Value output = Json::parse(eeprom_buffer);
        if(output.isObject()) {
            eepromJSON = &output.asObject();
        }
        else {
            output.free_parsed();
            eepromJSON = new Json::Object();
        }
    }
    return *eepromJSON;
}
void MRPC::save_settings() {
    Json::dump(settings(), eeprom_buffer, sizeof(eeprom_buffer));
    Serial.print("Saving to eeprom: ");
    Serial.println(eeprom_buffer);
    EEPROM.put(0, eeprom_buffer);
    EEPROM.commit();
}

void MRPC::reset_settings() {
    if (eepromJSON != NULL) {
        delete eepromJSON;
    }
    eepromJSON = new Json::Object();
    save_settings();
}

Service &MRPC::create_service(const char* name, ServiceMethod method) {
    Service *service = new Service(name, method);
    services[name] = service;
    return *service;
}

Publisher &MRPC::create_publisher(const char* name, PublisherMethod method, const char *path, unsigned int interval) {
    Publisher *publisher = new Publisher(method, path, interval);
    publishers[name] = publisher;
    return *publisher;
}

Json::Value doRPC(Path path, Json::Value value, bool &success) {
    if(!path.is_valid) return Json::Value::invalid();
    for(auto &service : services) {
        if(path.match(service.value)) {
            return service.value->method(value, success);
        }
    }
    return Json::Value::invalid();
}

void MRPC::on_recv(Json::Object &msg, UDPEndpoint from) {
    struct UDPEndpoint dst;
    dst = {from.ip, 50123};
    if (Message::is_request(msg)) {
        const char *src = msg["src"].asString();
        bool has_id = msg["id"].isInt();
        int req_id = has_id ? msg["id"].asInt() : 0;
        if (has_id && responded[src].already_responded(req_id)) {
            size_t cached_len = 0;
            const char *cached = responded[src].cached_reply(req_id, cached_len);
            if (cached && cached_len > 0) {
                transport->senddst_raw(cached, cached_len, &dst);
            }
            return;
        }
        Path path = Path(msg["dst"].asString());
        bool success = true;
        Json::Value response_value = doRPC(path, msg["value"], success);
        if (!response_value.isInvalid()) {
            Json::Object &response =
                has_id ?
                    Message::Create(req_id, guid().chars, src) :
                    Message::Create(guid().chars, src);
            if (success) {
                response["result"] = response_value;
            } else {
                response["error"] = response_value;
            }
            int measured = Json::measure(response);
            bool sent_raw = false;
            if (measured > 0) {
                size_t len = (size_t)measured;
                char *buf = (char*)malloc(len + 1);
                if (buf) {
                    int written = Json::dump(response, buf, len + 1);
                    if (written > 0) {
                        transport->senddst_raw(buf, (size_t)written, &dst);
                        if (has_id) {
                            responded[src].add_response(req_id, buf, (size_t)written);
                        }
                        sent_raw = true;
                    }
                    free(buf);
                }
            }
            if (!sent_raw) {
                if (has_id) {
                    responded[src].add_response(req_id);
                }
                transport->senddst(response, &dst);
            }
            delete &response;
        } else if (has_id) {
            responded[src].add_response(req_id);
        }
    } else if (Message::is_response(msg) && strcmp(msg["dst"].asString(), guid().chars) == 0) {
        if (results.has(msg["id"].asInt())) {
            Result *result = results[msg["id"].asInt()];
            if (result) {
                if (result->path[0] != 0 && result->path[0] != '*') {
                    path_cache[result->path].touch(from.ip, millis());
                }
                bool failure = msg["result"].type == JSON_INVALID;
                result->resolve(failure ? msg["error"] : msg["result"], !failure, from.ip);
            }
        }
    }
}

Result *MRPC::rpc(const char* path, Json::Value value) {
    int id = Message::id++;
    Json::Object &msg = Message::Create(id, guid().chars, path);
    msg["value"] = value;

    Result **slot = results.get_create(id);
    if (*slot) {
        (*slot)->cleanup();
        (*slot)->data.free_parsed();
        delete *slot;
    }
    Result *res = new Result();
    *slot = res;
    res->timestamp = millis();
    res->completed = false;
    res->success = false;
    if (path) {
        strncpy(res->path, path, sizeof(res->path) - 1);
        res->path[sizeof(res->path) - 1] = 0;
    }

    int measured = Json::measure(msg);
    if (measured > 0) {
        size_t len = (size_t)measured;
        char *buf = (char*)malloc(len + 1);
        if (buf) {
            int written = Json::dump(msg, buf, len + 1);
            if (written > 0) {
                PathCacheEntry *cached = (res->path[0] != 0 && res->path[0] != '*') ? path_cache.get(res->path) : nullptr;
                if (cached) {
                    for (uint8_t i = 0; i < cached->count; i++) {
                        IPAddress ip(cached->slots[i].ip);
                        res->add_pending_ip(ip);
                        struct UDPEndpoint ep{ip, transport->remote_port};
                        transport->senddst_raw(buf, (size_t)written, &ep);
                    }
                }
                res->pending_broadcast = true;
                transport->send_raw(buf, (size_t)written);
                res->packet_buf = buf;
                res->packet_len = (size_t)written;
                res->retries_left = 4;
                res->last_sent = millis();
            } else {
                free(buf);
            }
        }
    }

    // Don't free the value the caller passed in
    msg["value"] = 0;
    delete &msg;
    return res;
}
