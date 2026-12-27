#include "config_store.h"
#include <mrpc.h>

static void parseDefaultTargets(SwitchConfig &cfg) {
    String csv(TX_DEFAULT_TARGETS);
    int start = 0;
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        int comma = csv.indexOf(',', start);
        String token;
        if (comma >= 0) {
            token = csv.substring(start, comma);
            start = comma + 1;
        } else if (start <= (int)csv.length()) {
            token = csv.substring(start);
            start = csv.length() + 1;
        }
        token.trim();
        if (token.length() == 0) {
            token = String("Light") + String(i + 1);
        }
        strncpy(cfg.targets[i], token.c_str(), sizeof(cfg.targets[i]) - 1);
        cfg.targets[i][sizeof(cfg.targets[i]) - 1] = 0;
    }
}

void ConfigStore::load(SwitchConfig &cfg) {
    cfg = SwitchConfig();
    parseDefaultTargets(cfg);

    Json::Object &root = MRPC::settings();
    if (!root["aliases"].isArray() || root["aliases"].asArray().size() == 0) {
        if (!root["aliases"].isArray()) {
            root["aliases"] = new Json::Array();
        }
        root["aliases"].asArray().append(TX_DEFAULT_ALIAS);
        MRPC::save_settings();
    }

    if (!root["tx"].isObject()) {
        save(cfg);
        return;
    }

    Json::Object &tx = root["tx"].asObject();
    if (tx["gang_count"].isInt()) {
        int g = tx["gang_count"].asInt();
        if (g >= 1 && g <= BoardPins::MAX_GANGS) {
            cfg.gangCount = (uint8_t)g;
        }
    }
    if (tx["targets"].isArray()) {
        Json::Array &arr = tx["targets"].asArray();
        for (int i = 0; i < arr.size() && i < BoardPins::MAX_GANGS; i++) {
            if (arr[i].isString() && strlen(arr[i].asString()) > 0) {
                strncpy(cfg.targets[i], arr[i].asString(), sizeof(cfg.targets[i]) - 1);
                cfg.targets[i][sizeof(cfg.targets[i]) - 1] = 0;
            }
        }
    }
    if (tx["relay_map"].isArray()) {
        Json::Array &arr = tx["relay_map"].asArray();
        for (int i = 0; i < arr.size() && i < BoardPins::MAX_GANGS; i++) {
            if (arr[i].isInt()) {
                int r = arr[i].asInt();
                cfg.relayMap[i] = (r >= 0 && r < BoardPins::MAX_GANGS) ? (int8_t)r : -1;
            }
        }
    }
    if (tx["on_service"].isString() && strlen(tx["on_service"].asString()) > 0) {
        strncpy(cfg.onService, tx["on_service"].asString(), sizeof(cfg.onService) - 1);
        cfg.onService[sizeof(cfg.onService) - 1] = 0;
    }
    if (tx["dim_target"].isString()) {
        strncpy(cfg.dimTarget, tx["dim_target"].asString(), sizeof(cfg.dimTarget) - 1);
        cfg.dimTarget[sizeof(cfg.dimTarget) - 1] = 0;
    }
    if (tx["dim_service"].isString() && strlen(tx["dim_service"].asString()) > 0) {
        strncpy(cfg.dimService, tx["dim_service"].asString(), sizeof(cfg.dimService) - 1);
        cfg.dimService[sizeof(cfg.dimService) - 1] = 0;
    }
    if (tx["dim_step"].isFloat()) {
        cfg.dimStep = constrain(tx["dim_step"].asFloat(), 0.02f, 0.50f);
    } else if (tx["dim_step"].isInt()) {
        cfg.dimStep = constrain((float)tx["dim_step"].asInt() / 100.0f, 0.02f, 0.50f);
    }
    if (tx["invert_zones"].isBool()) cfg.invertZones = tx["invert_zones"].asBool();
    if (tx["invert_swipe"].isBool()) cfg.invertSwipe = tx["invert_swipe"].asBool();
    if (tx["nightlight"].isBool()) cfg.nightlight = tx["nightlight"].asBool();
    if (tx["led_brightness"].isInt()) {
        cfg.ledBrightness = (uint8_t)constrain(tx["led_brightness"].asInt(), 8, 255);
    }
    if (tx["led_color"].isArray() && tx["led_color"].asArray().size() >= 3) {
        Json::Array &c = tx["led_color"].asArray();
        for (uint8_t i = 0; i < 3; i++) {
            if (c[i].isInt()) cfg.ledColor[i] = (uint8_t)constrain(c[i].asInt(), 0, 255);
        }
    }
    if (tx["long_press_ms"].isInt()) {
        cfg.longPressMs = (uint16_t)constrain(tx["long_press_ms"].asInt(), 500, 10000);
    }
    if (tx["detached_mode"].isBool()) cfg.detachedMode = tx["detached_mode"].asBool();
}

void ConfigStore::save(const SwitchConfig &cfg) {
    Json::Object &root = MRPC::settings();
    if (root["tx"].isObject()) {
        root["tx"].free_parsed();
    }
    Json::Object &tx = *new Json::Object();
    root["tx"] = tx;

    tx["gang_count"] = (int)cfg.gangCount;
    Json::Array &targets = *new Json::Array();
    Json::Array &relayMap = *new Json::Array();
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        targets.append(cfg.targets[i]);
        relayMap.append((int)cfg.relayMap[i]);
    }
    tx["targets"] = targets;
    tx["relay_map"] = relayMap;
    tx["on_service"] = cfg.onService;
    tx["dim_target"] = cfg.dimTarget;
    tx["dim_service"] = cfg.dimService;
    tx["dim_step"] = cfg.dimStep;
    tx["invert_zones"] = cfg.invertZones;
    tx["invert_swipe"] = cfg.invertSwipe;
    tx["nightlight"] = cfg.nightlight;
    tx["led_brightness"] = (int)cfg.ledBrightness;
    Json::Array &ledColor = *new Json::Array();
    for (uint8_t i = 0; i < 3; i++) {
        ledColor.append((int)cfg.ledColor[i]);
    }
    tx["led_color"] = ledColor;
    tx["long_press_ms"] = (int)cfg.longPressMs;
    tx["detached_mode"] = cfg.detachedMode;

    MRPC::save_settings();
}

String ConfigStore::primaryAlias() {
    Json::Object &root = MRPC::settings();
    if (root["aliases"].isArray() && root["aliases"].asArray().size() > 0) {
        Json::Value &first = root["aliases"].asArray()[0];
        if (first.isString() && strlen(first.asString()) > 0) {
            return String(first.asString());
        }
    }
    return String(TX_DEFAULT_ALIAS);
}

String ConfigStore::hostname() {
    String raw = primaryAlias();
    String clean;
    for (unsigned int i = 0; i < raw.length() && clean.length() < 32; i++) {
        char c = raw.charAt(i);
        if (isalnum((unsigned char)c) || c == '-') {
            clean += c;
        } else if (c == '_' || c == ' ') {
            clean += '-';
        }
    }
    if (clean.length() == 0) {
        clean = "mrpc-tx-ultimate";
    }
    return clean;
}
