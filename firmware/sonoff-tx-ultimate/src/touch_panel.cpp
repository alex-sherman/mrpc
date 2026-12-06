#include "touch_panel.h"
#include "board_pins.h"

static constexpr uint8_t TOUCH_STATE_RELEASE = 1;
static constexpr uint8_t TOUCH_STATE_PRESS = 2;
static constexpr uint8_t TOUCH_STATE_SWIPE = 3;
static constexpr uint8_t TOUCH_STATE_ALL_FIELDS = 11;
static constexpr uint8_t TOUCH_STATE_SWIPE_RIGHT = 12;
static constexpr uint8_t TOUCH_STATE_SWIPE_LEFT = 13;

void TouchPanel::init(const SwitchConfig *config) {
    cfg = config;
    pinMode(BoardPins::TOUCH_POWER, OUTPUT);
    digitalWrite(BoardPins::TOUCH_POWER, BoardPins::TOUCH_POWER_ACTIVE_LOW ? LOW : HIGH);
    Serial2.begin(BoardPins::TOUCH_UART_BAUD, SERIAL_8N1, BoardPins::UART_RX, BoardPins::UART_TX);
}

uint8_t TouchPanel::mapPosToGang(uint8_t pos) const {
    uint8_t gangs = (cfg && cfg->gangCount >= 1) ? cfg->gangCount : 1;
    if (gangs > BoardPins::MAX_GANGS) gangs = BoardPins::MAX_GANGS;

    uint8_t idx = 0;
    if (gangs == 1) {
        idx = 0;
    } else if (gangs == 2) {
        idx = (pos <= 5) ? 0 : 1;
    } else if (gangs == 3) {
        if (pos <= 3) idx = 0;
        else if (pos <= 7) idx = 1;
        else idx = 2;
    } else {
        if (pos <= 2) idx = 0;
        else if (pos <= 5) idx = 1;
        else if (pos <= 8) idx = 2;
        else idx = 3;
    }

    if (cfg && cfg->invertZones) {
        idx = (gangs - 1) - idx;
    }
    return idx;
}

void TouchPanel::processFrame() {
    if (frameLen < 7) return;
    if (frame[0] != 0xAA || frame[1] != 0x55 || frame[2] != 0x01 || frame[3] != 0x02) {
        return;
    }

    uint8_t state = frame[4];
    uint8_t b5 = frame[5];
    uint8_t b6 = frame[6];

    if (state == TOUCH_STATE_PRESS && b5 != 0) {
        state = TOUCH_STATE_RELEASE;
    }
    if (state == TOUCH_STATE_RELEASE && b5 == TOUCH_STATE_ALL_FIELDS) {
        state = TOUCH_STATE_ALL_FIELDS;
    }
    if (state == TOUCH_STATE_SWIPE) {
        if (b5 == TOUCH_STATE_SWIPE_RIGHT) state = TOUCH_STATE_SWIPE_RIGHT;
        else if (b5 == TOUCH_STATE_SWIPE_LEFT) state = TOUCH_STATE_SWIPE_LEFT;
    }

    switch (state) {
        case TOUCH_STATE_PRESS: {
            if (b6 >= 1 && b6 <= 10) {
                uint8_t gang = mapPosToGang(b6);
                pressing = true;
                pressGang = gang;
                pressStartMs = millis();
                longPressFired = false;
                if (onPressCb) onPressCb(gang);
            }
            break;
        }
        case TOUCH_STATE_RELEASE: {
            if (b5 >= 17) {
                uint8_t rawPos = b5 - 16;
                if (!longPressFired && rawPos >= 1 && rawPos <= 10 && onLongPressCb) {
                    onLongPressCb(mapPosToGang(rawPos));
                }
            } else if (b5 >= 1 && b5 <= 10) {
                if (!longPressFired && onTapCb) {
                    onTapCb(mapPosToGang(b5));
                }
            }
            pressing = false;
            break;
        }
        case TOUCH_STATE_SWIPE_RIGHT:
        case TOUCH_STATE_SWIPE_LEFT: {
            pressing = false;
            bool up = (state == TOUCH_STATE_SWIPE_RIGHT);
            if (cfg && cfg->invertSwipe) up = !up;
            if (onSwipeCb) onSwipeCb(up);
            break;
        }
        case TOUCH_STATE_ALL_FIELDS: {
            pressing = false;
            if (onMultiTouchCb) onMultiTouchCb();
            break;
        }
        default:
            break;
    }
}

void TouchPanel::poll() {
    unsigned long now = millis();

    while (Serial2.available()) {
        uint8_t byteIn = (uint8_t)Serial2.read();

        if (frameLen == 0) {
            if (byteIn == 0xAA) {
                frame[frameLen++] = byteIn;
                lastByteMs = now;
            }
            continue;
        }

        if (byteIn == 0xAA && frameLen >= 7) {
            processFrame();
            frameLen = 0;
            frame[frameLen++] = byteIn;
            lastByteMs = now;
            continue;
        }

        if (frameLen < FRAME_CAP) {
            frame[frameLen++] = byteIn;
            lastByteMs = now;
        }
    }

    if (frameLen > 0 && (now - lastByteMs >= FRAME_GAP_MS)) {
        processFrame();
        frameLen = 0;
    }

    if (pressing && !longPressFired && cfg && (now - pressStartMs >= cfg->longPressMs)) {
        longPressFired = true;
        if (onLongPressCb) onLongPressCb(pressGang);
    }
}
