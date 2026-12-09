#pragma once

#include <Arduino.h>
#include <mrpc.h>
#include "board_pins.h"
#include "config_store.h"
#include "touch_panel.h"
#include "feedback_leds.h"
#include "haptic.h"

// Coordinates touch gestures, physical relays, LED/haptic feedback, and MRPC RPCs.
class SwitchController {
public:
    void init();
    void poll();

    const SwitchConfig &config() const { return cfg; }
    SwitchConfig &mutableConfig() { return cfg; }
    bool isGangOn(uint8_t gang) const { return gang < BoardPins::MAX_GANGS ? gangOn[gang] : false; }
    bool isRelayOn(uint8_t gang) const { return gang < BoardPins::MAX_GANGS ? relayOn[gang] : false; }
    bool isDirectRelayZone(uint8_t gang) const;
    float currentDimLevel() const { return dimLevel; }

    void tapGang(uint8_t gang);
    void setGangState(uint8_t gang, bool on);
    void toggleRelay(uint8_t gang);
    void setRelayState(uint8_t gang, bool on);
    void stepDim(bool up);
    void setDimLevel(float level);
    void saveAndApplyConfig();
    void setOtaProgress(uint8_t percent);

private:
    void registerServices();
    void applyRelayOutputs();
    void pollPendingToggles();

    static Json::Value svcLight(Json::Value &arg, bool &success);
    static Json::Value svcGang(Json::Value &arg, bool &success);
    static Json::Value svcDim(Json::Value &arg, bool &success);
    static Json::Value svcRelay(Json::Value &arg, bool &success);
    static Json::Value svcConfig(Json::Value &arg, bool &success);
    static Json::Value svcLed(Json::Value &arg, bool &success);
    static Json::Value svcReboot(Json::Value &arg, bool &success);

    static SwitchController *instance;

    SwitchConfig cfg;
    TouchPanel touch;
    FeedbackLeds leds;
    Haptic haptic;

    struct PendingToggle {
        bool active = false;
        bool anyOn = false;
        bool gotResponse = false;
        MRPC::Result *queryResult = nullptr;
        unsigned long startedMs = 0;
    };

    bool gangOn[BoardPins::MAX_GANGS] = {false, false, false, false};
    bool relayOn[BoardPins::MAX_GANGS] = {true, true, true, true};
    PendingToggle pendingToggles[BoardPins::MAX_GANGS];
    float dimLevel = 1.0f;
};
