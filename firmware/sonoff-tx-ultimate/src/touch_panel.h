#pragma once

#include <Arduino.h>
#include <functional>
#include "config_store.h"

// UART driver & gesture state machine for the TX Ultimate CA51F353S3 touch MCU.
class TouchPanel {
public:
    using GangCallback = std::function<void(uint8_t gang)>;
    using SwipeCallback = std::function<void(bool up)>;
    using VoidCallback = std::function<void()>;

    void init(const SwitchConfig *config);
    void poll();

    void setOnPress(GangCallback cb) { onPressCb = cb; }
    void setOnTap(GangCallback cb) { onTapCb = cb; }
    void setOnLongPress(GangCallback cb) { onLongPressCb = cb; }
    void setOnSwipe(SwipeCallback cb) { onSwipeCb = cb; }
    void setOnMultiTouch(VoidCallback cb) { onMultiTouchCb = cb; }

private:
    static constexpr size_t FRAME_CAP = 15;
    static constexpr unsigned long FRAME_GAP_MS = 10;

    uint8_t mapPosToGang(uint8_t pos) const;
    void processFrame();

    const SwitchConfig *cfg = nullptr;
    uint8_t frame[FRAME_CAP] = {0};
    size_t frameLen = 0;
    unsigned long lastByteMs = 0;

    bool pressing = false;
    uint8_t pressGang = 0;
    unsigned long pressStartMs = 0;
    bool longPressFired = false;

    GangCallback onPressCb;
    GangCallback onTapCb;
    GangCallback onLongPressCb;
    SwipeCallback onSwipeCb;
    VoidCallback onMultiTouchCb;
};
