#pragma once

#include <Arduino.h>
#include "board_pins.h"

#ifndef TX_GANG_COUNT
#define TX_GANG_COUNT 4
#endif

#ifndef TX_DEFAULT_ALIAS
#define TX_DEFAULT_ALIAS "TXUltimate"
#endif

#ifndef TX_DEFAULT_TARGETS
#define TX_DEFAULT_TARGETS "Light1,Light2,Light3,Light4"
#endif

struct SwitchConfig {
    uint8_t gangCount = TX_GANG_COUNT;
    char targets[BoardPins::MAX_GANGS][48] = {{0}};
    // Maps each touch zone (0..gangCount-1) to a physical relay index (0..3), or -1 for remote-only.
    // Default: only top zone (0) controls Relay 1 (GPIO18); lower zones are remote/MRPC-only.
    int8_t relayMap[BoardPins::MAX_GANGS] = {0, -1, -1, -1};
    char onService[32] = "light";
    char dimTarget[48] = {0};
    char dimService[32] = "level";
    float dimStep = 0.15f;
    bool invertZones = false;
    bool invertSwipe = false;
    bool nightlight = true;
    uint8_t ledBrightness = 96;
    uint8_t ledColor[3] = {72, 44, 14};
    uint16_t longPressMs = 2000;
    bool detachedMode = false;
};

namespace ConfigStore {
    void load(SwitchConfig &cfg);
    void save(const SwitchConfig &cfg);
    String primaryAlias();
    String hostname();
}
