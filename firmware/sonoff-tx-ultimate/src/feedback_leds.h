#pragma once

#include <Arduino.h>
#include <FastLED.h>
#include "board_pins.h"
#include "config_store.h"

// Drives the 32-LED WS2812B edge ring and status LED for tactile & state feedback.
class FeedbackLeds {
public:
    void init(const SwitchConfig *config);
    void poll(const bool gangOn[], const bool relayOn[], bool wifiConnected);

    void flashGang(uint8_t gang, CRGB color, uint16_t durationMs = 280);
    void showDimBar(float level, uint16_t durationMs = 1400);
    void setOtaProgress(uint8_t percent);

private:
    void paintGangSegment(uint8_t gang, CRGB color);
    void paintDimMeter(float level);
    void renderIdle(const bool gangOn[], const bool relayOn[], bool wifiConnected);

    CRGB leds[BoardPins::NUM_EDGE_LEDS];
    const SwitchConfig *cfg = nullptr;

    enum Overlay : uint8_t {
        NONE = 0,
        FLASH_GANG,
        DIM_BAR,
        OTA
    };

    Overlay overlay = NONE;
    uint8_t overlayGang = 0;
    CRGB overlayColor = CRGB::Black;
    float overlayLevel = 1.0f;
    uint8_t otaPercent = 0;
    unsigned long overlayUntilMs = 0;
    unsigned long lastRenderMs = 0;
};
