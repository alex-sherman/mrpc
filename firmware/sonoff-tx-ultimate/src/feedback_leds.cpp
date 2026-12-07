#include "feedback_leds.h"
#include <esp32-hal-rmt.h>

// US TX Ultimate 32-LED perimeter is 10 + 6 + 10 + 6 around the rectangle.
// In portrait orientation, the two 10-LED long edges run vertically (top -> bottom),
// matching the 10 vertical touch positions (1..10).
static constexpr uint8_t SIDE_A[10] = {31, 0, 1, 2, 3, 4, 5, 6, 7, 8};
static constexpr uint8_t SIDE_B[10] = {24, 23, 22, 21, 20, 19, 18, 17, 16, 15};
static constexpr uint8_t TOP_EDGE[6] = {25, 26, 27, 28, 29, 30};

static constexpr size_t SYMBOLS_PER_LED = 24;
static rmt_data_t rmtBuf[BoardPins::NUM_EDGE_LEDS * SYMBOLS_PER_LED];

static inline uint8_t scaleChannel(uint8_t val, uint8_t brightness) {
    return (uint8_t)(((uint16_t)val * (uint16_t)brightness) >> 8);
}

void FeedbackLeds::init(const SwitchConfig *config) {
    cfg = config;
    pinMode(BoardPins::STATUS_LED, OUTPUT);
    digitalWrite(BoardPins::STATUS_LED, HIGH);

    // Reserve all 8 RMT memory blocks (512 symbols) at 10 MHz (100 ns/tick) so
    // sending 32 LEDs (768 symbols) needs only a single hardware refill ISR,
    // preventing Wi-Fi interrupts from glitching the WS2812 timing.
    rmtReady = rmtInit(BoardPins::LED_RING, RMT_TX_MODE, RMT_MEM_NUM_BLOCKS_8, 10000000);
    if (rmtReady) {
        rmtSetEOT(BoardPins::LED_RING, LOW);
    }

    clearAll();
    flushIfDirty(true);
}

void FeedbackLeds::clearAll() {
    for (uint8_t i = 0; i < BoardPins::NUM_EDGE_LEDS; i++) {
        leds[i] = {0, 0, 0};
    }
}

void FeedbackLeds::setRow(uint8_t row, LedColor color) {
    if (row >= 10) return;
    if (cfg && cfg->invertZones) {
        row = 9 - row;
    }
    leds[SIDE_A[row]] = color;
    leds[SIDE_B[row]] = color;
}

void FeedbackLeds::flashGang(uint8_t gang, LedColor color, uint16_t durationMs) {
    overlay = FLASH_GANG;
    overlayGang = gang;
    overlayColor = color;
    overlayUntilMs = millis() + durationMs;
}

void FeedbackLeds::showDimBar(float level, uint16_t durationMs) {
    overlay = DIM_BAR;
    overlayLevel = constrain(level, 0.0f, 1.0f);
    overlayUntilMs = millis() + durationMs;
}

void FeedbackLeds::showTestPixel(uint8_t index, LedColor color, uint16_t durationMs) {
    overlay = TEST_PIXEL;
    testPixelIdx = index % BoardPins::NUM_EDGE_LEDS;
    overlayColor = color;
    overlayUntilMs = millis() + durationMs;
}

void FeedbackLeds::setOtaProgress(uint8_t percent) {
    overlay = OTA;
    otaPercent = constrain(percent, 0, 100);
    overlayUntilMs = millis() + 10000;
}

void FeedbackLeds::paintZoneMarker(uint8_t gang, LedColor centerColor, LedColor haloColor) {
    uint8_t gangs = (cfg && cfg->gangCount >= 1) ? cfg->gangCount : 1;
    if (gang >= gangs) return;

    if (gangs == 4) {
        // 4 evenly spaced touch markers along rows 0..9: centers at 0, 3, 6, 9.
        static constexpr uint8_t CENTERS[4] = {0, 3, 6, 9};
        uint8_t c = CENTERS[gang];
        if (haloColor.r || haloColor.g || haloColor.b) {
            if (c > 0) setRow(c - 1, haloColor);
            if (c < 9) setRow(c + 1, haloColor);
        }
        setRow(c, centerColor);
    } else if (gangs == 2) {
        // 2 cleanly separated touch zones: top centered at row 2, bottom at row 7.
        uint8_t c = (gang == 0) ? 2 : 7;
        if (haloColor.r || haloColor.g || haloColor.b) {
            setRow(c - 1, haloColor);
            setRow(c + 1, haloColor);
        }
        setRow(c, centerColor);
    } else if (gangs == 3) {
        static constexpr uint8_t CENTERS[3] = {1, 5, 8};
        uint8_t c = CENTERS[gang];
        if (haloColor.r || haloColor.g || haloColor.b) {
            if (c > 0) setRow(c - 1, haloColor);
            if (c < 9) setRow(c + 1, haloColor);
        }
        setRow(c, centerColor);
    } else {
        setRow(4, centerColor);
        setRow(5, centerColor);
    }
}

void FeedbackLeds::paintDimMeter(float level) {
    clearAll();
    LedColor base = cfg ? LedColor{cfg->ledColor[0], cfg->ledColor[1], cfg->ledColor[2]}
                        : LedColor{72, 44, 14};
    uint8_t litRows = (uint8_t)constrain((int)roundf(level * 10.0f), 1, 10);
    for (uint8_t i = 0; i < litRows; i++) {
        setRow(9 - i, base);
    }
}

void FeedbackLeds::renderIdle(const bool gangOn[], const bool relayOn[], bool wifiConnected) {
    (void)gangOn;
    clearAll();

    uint8_t gangs = (cfg && cfg->gangCount >= 1) ? cfg->gangCount : 1;
    bool nightlight = cfg ? cfg->nightlight : true;

    if (!wifiConnected) {
        for (uint8_t i = 0; i < 6; i++) {
            leds[TOP_EDGE[i]] = {120, 55, 0};
        }
    }

    LedColor base = cfg ? LedColor{cfg->ledColor[0], cfg->ledColor[1], cfg->ledColor[2]}
                        : LedColor{72, 44, 14};

    for (uint8_t g = 0; g < gangs; g++) {
        int8_t mappedRelay = cfg ? cfg->relayMap[g] : -1;
        bool hasRelay = (mappedRelay >= 0 && mappedRelay < BoardPins::MAX_GANGS);

        if (hasRelay && cfg && cfg->detachedMode && !relayOn[mappedRelay]) {
            paintZoneMarker(g, {255, 45, 0}, {0, 0, 0});
        } else if (nightlight) {
            paintZoneMarker(g, base, {0, 0, 0});
        }
    }
}

void FeedbackLeds::flushIfDirty(bool force) {
    if (!rmtReady) return;
    uint8_t brightness = cfg ? cfg->ledBrightness : 96;
    if (!force && brightness == lastSentBrightness && memcmp(leds, lastSent, sizeof(leds)) == 0) {
        return;
    }
    size_t symIdx = 0;
    for (uint8_t i = 0; i < BoardPins::NUM_EDGE_LEDS; i++) {
        // WS2812B / WS2811 GRB wire order.
        uint8_t grb[3] = {
            scaleChannel(leds[i].g, brightness),
            scaleChannel(leds[i].r, brightness),
            scaleChannel(leds[i].b, brightness)
        };
        for (uint8_t c = 0; c < 3; c++) {
            for (int8_t bit = 7; bit >= 0; bit--) {
                if (grb[c] & (1U << bit)) {
                    rmtBuf[symIdx].level0 = 1;
                    rmtBuf[symIdx].duration0 = 8; // 0.8 us HIGH
                    rmtBuf[symIdx].level1 = 0;
                    rmtBuf[symIdx].duration1 = 4; // 0.4 us LOW
                } else {
                    rmtBuf[symIdx].level0 = 1;
                    rmtBuf[symIdx].duration0 = 4; // 0.4 us HIGH
                    rmtBuf[symIdx].level1 = 0;
                    rmtBuf[symIdx].duration1 = 8; // 0.8 us LOW
                }
                symIdx++;
            }
        }
    }

    if (rmtWrite(BoardPins::LED_RING, rmtBuf, symIdx, 50)) {
        memcpy(lastSent, leds, sizeof(leds));
        lastSentBrightness = brightness;
    }
}

void FeedbackLeds::poll(const bool gangOn[], const bool relayOn[], bool wifiConnected) {
    unsigned long now = millis();
    if (now - lastRenderMs < 40) return;
    lastRenderMs = now;

    // Status LED: solid ON when connected, slow blink when offline/AP.
    if (wifiConnected) {
        digitalWrite(BoardPins::STATUS_LED, LOW);
    } else {
        digitalWrite(BoardPins::STATUS_LED, ((now / 400) % 2) ? HIGH : LOW);
    }

    if (overlay != NONE && (long)(now - overlayUntilMs) >= 0) {
        overlay = NONE;
    }

    if (overlay == OTA) {
        clearAll();
        uint8_t count = (uint8_t)((otaPercent * BoardPins::NUM_EDGE_LEDS) / 100);
        for (uint8_t i = 0; i < count; i++) {
            leds[i] = {0, 180, 255};
        }
    } else if (overlay == TEST_PIXEL) {
        clearAll();
        leds[testPixelIdx] = overlayColor;
    } else if (overlay == DIM_BAR) {
        paintDimMeter(overlayLevel);
    } else {
        renderIdle(gangOn, relayOn, wifiConnected);
        if (overlay == FLASH_GANG) {
            paintZoneMarker(overlayGang, overlayColor, overlayColor);
        }
    }

    flushIfDirty(false);
}
