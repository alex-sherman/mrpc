#pragma once

#include <Arduino.h>
#include "board_pins.h"
#include "config_store.h"

struct LedColor {
    uint8_t r = 0;
    uint8_t g = 0;
    uint8_t b = 0;

    bool operator==(const LedColor &o) const {
        return r == o.r && g == o.g && b == o.b;
    }
    bool operator!=(const LedColor &o) const {
        return !(*this == o);
    }
};

// Drives the 32-LED WS2812B edge ring via ESP32 hardware RMT (zero bit-banging)
// and updates only when pixels actually change.
class FeedbackLeds {
public:
    void init(const SwitchConfig *config);
    void poll(const bool gangOn[], const bool relayOn[], bool wifiConnected);

    void flashGang(uint8_t gang, LedColor color, uint16_t durationMs = 280);
    void showDimBar(float level, uint16_t durationMs = 1400);
    void showTestPixel(uint8_t index, LedColor color, uint16_t durationMs = 5000);
    void setOtaProgress(uint8_t percent);

private:
    void clearAll();
    void setRow(uint8_t row, LedColor color);
    void paintZoneMarker(uint8_t gang, LedColor centerColor, LedColor haloColor);
    void paintDimMeter(float level);
    void renderIdle(const bool gangOn[], const bool relayOn[], bool wifiConnected);
    void flushIfDirty(bool force = false);

    LedColor leds[BoardPins::NUM_EDGE_LEDS];
    LedColor lastSent[BoardPins::NUM_EDGE_LEDS];
    uint8_t lastSentBrightness = 0;
    const SwitchConfig *cfg = nullptr;
    bool rmtReady = false;

    enum Overlay : uint8_t {
        NONE = 0,
        FLASH_GANG,
        DIM_BAR,
        TEST_PIXEL,
        OTA
    };

    Overlay overlay = NONE;
    uint8_t overlayGang = 0;
    uint8_t testPixelIdx = 0;
    LedColor overlayColor = {0, 0, 0};
    float overlayLevel = 1.0f;
    uint8_t otaPercent = 0;
    unsigned long overlayUntilMs = 0;
    unsigned long lastRenderMs = 0;
};
