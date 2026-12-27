#include "switch_controller.h"

SwitchController *SwitchController::instance = nullptr;

static String buildPath(const char *target, const char *service) {
    String p(target);
    p += ".";
    p += service;
    return p;
}

void SwitchController::init() {
    instance = this;

    // Keep speaker amplifier off when unused.
    pinMode(BoardPins::PA_POWER, OUTPUT);
    digitalWrite(BoardPins::PA_POWER, LOW);

    ConfigStore::load(cfg);

    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        pinMode(BoardPins::RELAY[i], OUTPUT);
        relayOn[i] = false;
    }
    if (cfg.detachedMode) {
        for (uint8_t g = 0; g < cfg.gangCount; g++) {
            int8_t r = cfg.relayMap[g];
            if (r >= 0 && r < BoardPins::MAX_GANGS) {
                relayOn[r] = true;
            }
        }
    }
    applyRelayOutputs();

    haptic.init();
    leds.init(&cfg);
    touch.init(&cfg);

    touch.setOnPress([this](uint8_t gang) {
        leds.flashGang(gang, {255, 255, 255}, 180);
    });
    touch.setOnTap([this](uint8_t gang) {
        tapGang(gang);
    });
    touch.setOnLongPress([this](uint8_t gang) {
        if (!cfg.detachedMode || gang >= cfg.gangCount) return;
        int8_t r = cfg.relayMap[gang];
        if (r >= 0 && r < BoardPins::MAX_GANGS) {
            toggleRelay((uint8_t)r);
            leds.flashGang(gang, {255, 255, 255}, 400);
        }
    });
    touch.setOnSwipe([this](bool up) {
        stepDim(up);
    });
    touch.setOnMultiTouch([this]() {
        haptic.tap();
        cfg.nightlight = !cfg.nightlight;
        ConfigStore::save(cfg);
        leds.flashGang(0, {255, 255, 255}, 220);
    });

    registerServices();
}

void SwitchController::applyRelayOutputs() {
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        digitalWrite(BoardPins::RELAY[i], relayOn[i] ? HIGH : LOW);
    }
}

bool SwitchController::isDirectRelayZone(uint8_t gang) const {
    return gang < cfg.gangCount && !cfg.detachedMode &&
           cfg.relayMap[gang] >= 0 && cfg.relayMap[gang] < BoardPins::MAX_GANGS;
}

void SwitchController::tapGang(uint8_t gang) {
    if (gang >= cfg.gangCount) return;
    if (isDirectRelayZone(gang)) {
        uint8_t r = (uint8_t)cfg.relayMap[gang];
        relayOn[r] = !relayOn[r];
        applyRelayOutputs();
        haptic.tap();
        leds.flashGang(gang, {255, 255, 255}, 220);
        return;
    }

    haptic.tap();
    leds.flashGang(gang, {255, 255, 255}, 220);

    // Pre-toggle query: OR all responses from the target (including multi-bulb groups),
    // then flip once all cached IPs reply (or after a short collection window).
    String path = buildPath(cfg.targets[gang], cfg.onService);
    MRPC::Result *res = MRPC::rpc(path.c_str(), Json::Value());
    PendingToggle &pt = pendingToggles[gang];
    pt.active = true;
    pt.anyOn = false;
    pt.gotResponse = false;
    pt.queryResult = res;
    pt.startedMs = millis();

    if (res) {
        res->when([this](Json::Value val, bool success, Json::Value ctx) {
            if (!success || !ctx.isInt()) return;
            int idx = ctx.asInt();
            if (idx >= 0 && idx < BoardPins::MAX_GANGS && pendingToggles[idx].active &&
                (val.isBool() || val.isNull())) {
                pendingToggles[idx].gotResponse = true;
                if (val.isBool()) {
                    pendingToggles[idx].anyOn = pendingToggles[idx].anyOn || (bool)val.asBool();
                }
            }
        }, Json::Value((int)gang));
    }
}

void SwitchController::setGangState(uint8_t gang, bool on) {
    if (gang >= cfg.gangCount) return;
    if (isDirectRelayZone(gang)) {
        uint8_t r = (uint8_t)cfg.relayMap[gang];
        relayOn[r] = on;
        applyRelayOutputs();
        haptic.tap();
        leds.flashGang(gang, {255, 255, 255}, 220);
        return;
    }
    gangOn[gang] = on;

    String path = buildPath(cfg.targets[gang], cfg.onService);
    MRPC::Result *res = MRPC::rpc(path.c_str(), Json::Value(on));
    if (res) {
        res->when([this](Json::Value val, bool success, Json::Value ctx) {
            if (!success || !ctx.isInt()) return;
            int idx = ctx.asInt();
            if (idx >= 0 && idx < BoardPins::MAX_GANGS && val.isBool()) {
                gangOn[idx] = (bool)val.asBool();
            }
        }, Json::Value((int)gang));
    }
}

void SwitchController::toggleRelay(uint8_t relayIdx) {
    if (relayIdx >= BoardPins::MAX_GANGS) return;
    setRelayState(relayIdx, !relayOn[relayIdx]);
}

void SwitchController::setRelayState(uint8_t relayIdx, bool on) {
    if (relayIdx >= BoardPins::MAX_GANGS) return;
    relayOn[relayIdx] = on;
    applyRelayOutputs();
    haptic.longPress();
    for (uint8_t g = 0; g < cfg.gangCount; g++) {
        if (cfg.relayMap[g] == (int8_t)relayIdx) {
            leds.flashGang(g, {255, 255, 255}, 400);
            break;
        }
    }
}

void SwitchController::stepDim(bool up) {
    float delta = up ? cfg.dimStep : -cfg.dimStep;
    setDimLevel(dimLevel + delta);
}

void SwitchController::setDimLevel(float level) {
    float clamped = constrain(level, 0.05f, 1.0f);
    dimLevel = roundf(clamped * 100.0f) / 100.0f;

    haptic.swipe();
    leds.showDimBar(dimLevel);

    if (cfg.dimTarget[0] != '\0') {
        String dimPath = buildPath(cfg.dimTarget, cfg.dimService);
        MRPC::rpc(dimPath.c_str(), Json::Value(dimLevel));
        return;
    }

    for (uint8_t i = 0; i < cfg.gangCount; i++) {
        if (isDirectRelayZone(i)) continue;
        if (!gangOn[i]) {
            gangOn[i] = true;
            String onPath = buildPath(cfg.targets[i], cfg.onService);
            MRPC::rpc(onPath.c_str(), Json::Value(true));
        }
        String dimPath = buildPath(cfg.targets[i], cfg.dimService);
        MRPC::rpc(dimPath.c_str(), Json::Value(dimLevel));
    }
}

void SwitchController::saveAndApplyConfig() {
    ConfigStore::save(cfg);
    applyRelayOutputs();
}

void SwitchController::setOtaProgress(uint8_t percent) {
    leds.setOtaProgress(percent);
    leds.poll(gangOn, relayOn, MRPC::is_connected());
}

void SwitchController::pollPendingToggles() {
    unsigned long now = millis();
    for (uint8_t g = 0; g < cfg.gangCount; g++) {
        PendingToggle &pt = pendingToggles[g];
        if (!pt.active) continue;

        unsigned long elapsed = now - pt.startedMs;
        bool done = (pt.queryResult && pt.queryResult->completed) || (elapsed >= 600);

        if (done) {
            bool nextState = pt.gotResponse ? !pt.anyOn : !gangOn[g];
            pt.active = false;
            pt.queryResult = nullptr;
            setGangState(g, nextState);
        }
    }
}

void SwitchController::poll() {
    touch.poll();
    haptic.poll();
    pollPendingToggles();
    leds.poll(gangOn, relayOn, MRPC::is_connected());
}

void SwitchController::registerServices() {
    MRPC::create_service("light", &SwitchController::svcLight);
    MRPC::create_service("gang", &SwitchController::svcGang);
    MRPC::create_service("dim", &SwitchController::svcDim);
    MRPC::create_service("relay", &SwitchController::svcRelay);
    MRPC::create_service("config", &SwitchController::svcConfig);
    MRPC::create_service("led", &SwitchController::svcLed);
    MRPC::create_service("reboot", &SwitchController::svcReboot);
}

Json::Value SwitchController::svcLight(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    int8_t r = self->cfg.relayMap[0];
    uint8_t relayIdx = (r >= 0 && r < BoardPins::MAX_GANGS) ? (uint8_t)r : 0;
    if (arg.isBool()) {
        self->relayOn[relayIdx] = (bool)arg.asBool();
        self->applyRelayOutputs();
    }
    return self->relayOn[relayIdx];
}

Json::Value SwitchController::svcGang(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    if (arg.isInt()) {
        int idx = arg.asInt();
        if (idx < 0 || idx >= self->cfg.gangCount) {
            success = false;
            return "invalid gang index";
        }
        self->tapGang((uint8_t)idx);
        return self->gangOn[idx];
    }
    if (arg.isArray() && arg.asArray().size() >= 2 && arg.asArray()[0].isInt() && arg.asArray()[1].isBool()) {
        int idx = arg.asArray()[0].asInt();
        if (idx < 0 || idx >= self->cfg.gangCount) {
            success = false;
            return "invalid gang index";
        }
        self->setGangState((uint8_t)idx, (bool)arg.asArray()[1].asBool());
        return self->gangOn[idx];
    }

    Json::Array &arr = *new Json::Array();
    for (uint8_t i = 0; i < self->cfg.gangCount; i++) {
        int8_t r = self->cfg.relayMap[i];
        Json::Object &g = *new Json::Object();
        g["index"] = (int)i;
        g["target"] = self->cfg.targets[i];
        g["on"] = self->isDirectRelayZone(i) ? self->relayOn[r] : self->gangOn[i];
        g["relay_index"] = (int)r;
        g["relay"] = (r >= 0 && r < BoardPins::MAX_GANGS) ? self->relayOn[r] : false;
        arr.append(g);
    }
    return arr;
}

Json::Value SwitchController::svcDim(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    if (arg.isFloat()) {
        self->setDimLevel(arg.asFloat());
    } else if (arg.isInt()) {
        int v = arg.asInt();
        self->setDimLevel(v > 1 ? (float)v / 100.0f : (float)v);
    }
    return self->dimLevel;
}

Json::Value SwitchController::svcRelay(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    if (arg.isInt()) {
        int idx = arg.asInt();
        if (idx < 0 || idx >= BoardPins::MAX_GANGS) {
            success = false;
            return "invalid relay index";
        }
        self->toggleRelay((uint8_t)idx);
        return self->relayOn[idx];
    }
    if (arg.isArray() && arg.asArray().size() >= 2 && arg.asArray()[0].isInt() && arg.asArray()[1].isBool()) {
        int idx = arg.asArray()[0].asInt();
        if (idx < 0 || idx >= BoardPins::MAX_GANGS) {
            success = false;
            return "invalid relay index";
        }
        self->setRelayState((uint8_t)idx, (bool)arg.asArray()[1].asBool());
        return self->relayOn[idx];
    }

    Json::Array &arr = *new Json::Array();
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        arr.append(self->relayOn[i]);
    }
    return arr;
}

Json::Value SwitchController::svcConfig(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    if (arg.isObject()) {
        Json::Object &obj = arg.asObject();
        SwitchConfig &c = self->cfg;
        if (obj["gang_count"].isInt()) {
            int g = obj["gang_count"].asInt();
            if (g >= 1 && g <= BoardPins::MAX_GANGS) c.gangCount = (uint8_t)g;
        }
        if (obj["targets"].isArray()) {
            Json::Array &arr = obj["targets"].asArray();
            for (int i = 0; i < arr.size() && i < BoardPins::MAX_GANGS; i++) {
                if (arr[i].isString() && strlen(arr[i].asString()) > 0) {
                    strncpy(c.targets[i], arr[i].asString(), sizeof(c.targets[i]) - 1);
                    c.targets[i][sizeof(c.targets[i]) - 1] = 0;
                }
            }
        }
        if (obj["relay_map"].isArray()) {
            Json::Array &arr = obj["relay_map"].asArray();
            for (int i = 0; i < arr.size() && i < BoardPins::MAX_GANGS; i++) {
                if (arr[i].isInt()) {
                    int r = arr[i].asInt();
                    c.relayMap[i] = (r >= 0 && r < BoardPins::MAX_GANGS) ? (int8_t)r : -1;
                }
            }
        }
        if (obj["on_service"].isString() && strlen(obj["on_service"].asString()) > 0) {
            strncpy(c.onService, obj["on_service"].asString(), sizeof(c.onService) - 1);
            c.onService[sizeof(c.onService) - 1] = 0;
        }
        if (obj["dim_target"].isString()) {
            strncpy(c.dimTarget, obj["dim_target"].asString(), sizeof(c.dimTarget) - 1);
            c.dimTarget[sizeof(c.dimTarget) - 1] = 0;
        }
        if (obj["dim_service"].isString() && strlen(obj["dim_service"].asString()) > 0) {
            strncpy(c.dimService, obj["dim_service"].asString(), sizeof(c.dimService) - 1);
            c.dimService[sizeof(c.dimService) - 1] = 0;
        }
        if (obj["dim_step"].isFloat()) {
            c.dimStep = constrain(obj["dim_step"].asFloat(), 0.02f, 0.50f);
        }
        if (obj["invert_zones"].isBool()) c.invertZones = obj["invert_zones"].asBool();
        if (obj["invert_swipe"].isBool()) c.invertSwipe = obj["invert_swipe"].asBool();
        if (obj["nightlight"].isBool()) c.nightlight = obj["nightlight"].asBool();
        if (obj["led_brightness"].isInt()) {
            c.ledBrightness = (uint8_t)constrain(obj["led_brightness"].asInt(), 8, 255);
        }
        if (obj["long_press_ms"].isInt()) {
            c.longPressMs = (uint16_t)constrain(obj["long_press_ms"].asInt(), 500, 10000);
        }
        if (obj["detached_mode"].isBool()) c.detachedMode = obj["detached_mode"].asBool();
        self->saveAndApplyConfig();
    }

    return MRPC::settings()["tx"].asObject().clone();
}

Json::Value SwitchController::svcLed(Json::Value &arg, bool &success) {
    SwitchController *self = instance;
    if (!self) { success = false; return "uninitialized"; }

    if (arg.isArray()) {
        Json::Array &arr = arg.asArray();
        if (arr.size() >= 4 && arr[0].isInt() && arr[1].isInt() && arr[2].isInt() && arr[3].isInt()) {
            uint8_t idx = (uint8_t)constrain(arr[0].asInt(), 0, BoardPins::NUM_EDGE_LEDS - 1);
            LedColor c = {
                (uint8_t)constrain(arr[1].asInt(), 0, 255),
                (uint8_t)constrain(arr[2].asInt(), 0, 255),
                (uint8_t)constrain(arr[3].asInt(), 0, 255)
            };
            self->leds.showTestPixel(idx, c, 5000);
            return true;
        } else if (arr.size() == 3 && arr[0].isInt() && arr[1].isInt() && arr[2].isInt()) {
            for (uint8_t i = 0; i < 3; i++) {
                self->cfg.ledColor[i] = (uint8_t)constrain(arr[i].asInt(), 0, 255);
            }
            self->saveAndApplyConfig();
        }
    }

    Json::Array &out = *new Json::Array();
    for (uint8_t i = 0; i < 3; i++) {
        out.append((int)self->cfg.ledColor[i]);
    }
    return out;
}

Json::Value SwitchController::svcReboot(Json::Value &arg, bool &success) {
    if (arg.isBool() && arg.asBool()) {
        delay(100);
        ESP.restart();
        return true;
    }
    return false;
}
