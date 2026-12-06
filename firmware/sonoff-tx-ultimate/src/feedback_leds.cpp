#include "feedback_leds.h"

// Vertical edge columns (top -> bottom) around the US 32-LED perimeter.
static constexpr uint8_t LEFT_COL[8]  = {31, 30, 29, 28, 27, 26, 25, 24};
static constexpr uint8_t RIGHT_COL[8] = {8,  9,  10, 11, 12, 13, 14, 15};
static constexpr bool ENABLE_EDGE_LEDS = false;

void FeedbackLeds::init(const SwitchConfig *config) {
    cfg = config;
    pinMode(BoardPins::STATUS_LED, OUTPUT);
    digitalWrite(BoardPins::STATUS_LED, HIGH);
    FastLED.addLeds<WS2812B, BoardPins::LED_RING, GRB>(leds, BoardPins::NUM_EDGE_LEDS);
    FastLED.setBrightness(cfg ? cfg->ledBrightness : 96);
    fill_solid(leds, BoardPins::NUM_EDGE_LEDS, CRGB::Black);
    FastLED.show();
}

void FeedbackLeds::flashGang(uint8_t gang, CRGB color, uint16_t durationMs) {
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

void FeedbackLeds::setOtaProgress(uint8_t percent) {
    overlay = OTA;
    otaPercent = constrain(percent, 0, 100);
    overlayUntilMs = millis() + 10000;
}

void FeedbackLeds::paintGangSegment(uint8_t gang, CRGB color) {
    uint8_t gangs = (cfg && cfg->gangCount >= 1) ? cfg->gangCount : 1;
    if (gang >= gangs) return;

    uint8_t perBand = 8 / gangs;
    uint8_t startRow = gang * perBand;
    uint8_t endRow = (gang == gangs - 1) ? 8 : (startRow + perBand);

    for (uint8_t r = startRow; r < endRow; r++) {
        leds[LEFT_COL[r]] = color;
        leds[RIGHT_COL[r]] = color;
    }
}

void FeedbackLeds::paintDimMeter(float level) {
    fill_solid(leds, BoardPins::NUM_EDGE_LEDS, CRGB(4, 6, 5));
    uint8_t litRows = (uint8_t)constrain((int)roundf(level * 8.0f), 1, 8);
    for (uint8_t i = 0; i < litRows; i++) {
        uint8_t row = 7 - i; // Bottom-to-top fill
        CRGB c = blend(CRGB(20, 110, 50), CRGB(12, 220, 105), (i * 255) / 7);
        leds[LEFT_COL[row]] = c;
        leds[RIGHT_COL[row]] = c;
    }
    if (level >= 0.99f) {
        for (uint8_t i = 0; i <= 7; i++) {
            leds[i] = CRGB(12, 220, 105);
        }
    }
}

void FeedbackLeds::renderIdle(const bool gangOn[], const bool relayOn[], bool wifiConnected) {
    uint8_t gangs = (cfg && cfg->gangCount >= 1) ? cfg->gangCount : 1;
    bool nightlight = cfg ? cfg->nightlight : true;

    CRGB nightColor = nightlight ? CRGB(14, 9, 2) : CRGB::Black;
    fill_solid(leds, BoardPins::NUM_EDGE_LEDS, nightColor);

    if (!wifiConnected) {
        // Gentle amber breath on top edge while connecting / AP mode.
        uint8_t pulse = beatsin8(24, 15, 110);
        for (uint8_t i = 1; i <= 6; i++) {
            leds[i] = CRGB(pulse, pulse / 2, 0);
        }
    }

    for (uint8_t g = 0; g < gangs; g++) {
        int8_t mappedRelay = cfg ? cfg->relayMap[g] : -1;
        bool hasRelay = (mappedRelay >= 0 && mappedRelay < BoardPins::MAX_GANGS);
        bool directRelay = hasRelay && cfg && !cfg->detachedMode;

        bool isOn = directRelay ? relayOn[mappedRelay] : gangOn[g];
        CRGB c = isOn ? CRGB(12, 206, 97) : nightColor;
        paintGangSegment(g, c);

        // In detached mode, highlight physical relay OFF state in amber-red.
        if (hasRelay && cfg && cfg->detachedMode && !relayOn[mappedRelay]) {
            uint8_t perBand = 8 / gangs;
            uint8_t row = g * perBand;
            leds[LEFT_COL[row]] = CRGB(255, 45, 0);
            leds[RIGHT_COL[row]] = CRGB(255, 45, 0);
        }
    }
}

void FeedbackLeds::poll(const bool gangOn[], const bool relayOn[], bool wifiConnected) {
    unsigned long now = millis();
    if (now - lastRenderMs < 33) return;
    lastRenderMs = now;

    // Status LED: solid ON when connected, slow blink when offline/AP.
    if (wifiConnected) {
        digitalWrite(BoardPins::STATUS_LED, LOW);
    } else {
        digitalWrite(BoardPins::STATUS_LED, ((now / 400) % 2) ? HIGH : LOW);
    }

    if (!ENABLE_EDGE_LEDS) return;

    if (cfg) {
        FastLED.setBrightness(cfg->ledBrightness);
    }

    if (overlay != NONE && (long)(now - overlayUntilMs) >= 0) {
        overlay = NONE;
    }

    if (overlay == OTA) {
        fill_solid(leds, BoardPins::NUM_EDGE_LEDS, CRGB::Black);
        uint8_t count = (uint8_t)((otaPercent * BoardPins::NUM_EDGE_LEDS) / 100);
        for (uint8_t i = 0; i < count; i++) {
            leds[i] = CRGB(0, 180, 255);
        }
    } else if (overlay == DIM_BAR) {
        paintDimMeter(overlayLevel);
    } else {
        renderIdle(gangOn, relayOn, wifiConnected);
        if (overlay == FLASH_GANG) {
            paintGangSegment(overlayGang, overlayColor);
        }
    }

    FastLED.show();
}
