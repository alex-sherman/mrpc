#pragma once

#include <Arduino.h>

// Non-blocking haptic feedback driver for the TX Ultimate vibration motor.
class Haptic {
public:
    void init();
    void poll();
    void tap();
    void swipe();
    void longPress();

private:
    enum Pattern : uint8_t {
        IDLE = 0,
        SINGLE,
        DOUBLE_ON1,
        DOUBLE_OFF,
        DOUBLE_ON2
    };

    Pattern pattern = IDLE;
    unsigned long phaseStartMs = 0;
    uint16_t durationMs = 0;
};
