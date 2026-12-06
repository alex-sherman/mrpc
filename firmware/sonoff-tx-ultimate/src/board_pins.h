#pragma once

#include <Arduino.h>

// Sonoff TX Ultimate US (T5-2C-120 / T5-4C-120) hardware pinout.
namespace BoardPins {
    constexpr uint8_t MAX_GANGS = 4;
    constexpr uint8_t RELAY[MAX_GANGS] = {18, 17, 27, 23};

    // CA51F353S3 touch coprocessor UART + active-LOW power enable.
    constexpr uint8_t TOUCH_POWER = 5;
    constexpr bool TOUCH_POWER_ACTIVE_LOW = true;
    constexpr uint8_t UART_TX = 19;
    constexpr uint8_t UART_RX = 22;
    constexpr uint32_t TOUCH_UART_BAUD = 115200;

    // Addressable WS2812B edge ring (32 LEDs on US 120-type portrait models).
    constexpr uint8_t LED_RING = 13;
    constexpr uint8_t NUM_EDGE_LEDS = 32;
    constexpr uint8_t STATUS_LED = 33;

    // Haptic vibration motor & I2S audio amplifier power.
    constexpr uint8_t VIBRA_MOTOR = 21;
    constexpr uint8_t PA_POWER = 26;
    constexpr uint8_t I2S_BCLK = 2;
    constexpr uint8_t I2S_LRCLK = 4;
    constexpr uint8_t I2S_DOUT = 15;
}
