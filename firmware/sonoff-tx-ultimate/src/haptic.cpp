#include "haptic.h"
#include "board_pins.h"

void Haptic::init() {
    pinMode(BoardPins::VIBRA_MOTOR, OUTPUT);
    digitalWrite(BoardPins::VIBRA_MOTOR, LOW);
}

void Haptic::tap() {
    pattern = SINGLE;
    durationMs = 45;
    phaseStartMs = millis();
    digitalWrite(BoardPins::VIBRA_MOTOR, HIGH);
}

void Haptic::swipe() {
    pattern = SINGLE;
    durationMs = 35;
    phaseStartMs = millis();
    digitalWrite(BoardPins::VIBRA_MOTOR, HIGH);
}

void Haptic::longPress() {
    pattern = DOUBLE_ON1;
    durationMs = 80;
    phaseStartMs = millis();
    digitalWrite(BoardPins::VIBRA_MOTOR, HIGH);
}

void Haptic::poll() {
    if (pattern == IDLE) return;

    unsigned long elapsed = millis() - phaseStartMs;
    if (elapsed < durationMs) return;

    switch (pattern) {
        case SINGLE:
        case DOUBLE_ON2:
            digitalWrite(BoardPins::VIBRA_MOTOR, LOW);
            pattern = IDLE;
            break;
        case DOUBLE_ON1:
            digitalWrite(BoardPins::VIBRA_MOTOR, LOW);
            pattern = DOUBLE_OFF;
            durationMs = 60;
            phaseStartMs = millis();
            break;
        case DOUBLE_OFF:
            digitalWrite(BoardPins::VIBRA_MOTOR, HIGH);
            pattern = DOUBLE_ON2;
            durationMs = 80;
            phaseStartMs = millis();
            break;
        default:
            digitalWrite(BoardPins::VIBRA_MOTOR, LOW);
            pattern = IDLE;
            break;
    }
}
