# d1-mini-lux

ESP8266 Wemos D1 Mini + VEML7700 ambient light sensor firmware that drives a Samsung Frame TV's Art Mode brightness directly over WebSocket (`ws://<host>:8001`) and also exposes MRPC services on UDP port `50123`.

## Wiring

Direct plug-in along the `3V3..D5` header (`3Vo` pin clipped/skipped so `D8` stays LOW at boot):

| VEML7700 | D1 Mini | Notes |
|---|---|---|
| `VIN` | `3V3` | 3.3 V supply |
| `3Vo` | *(skip `D8`)* | Leave unconnected / clipped |
| `GND` | `D7` (GPIO13) | Driven `OUTPUT LOW` |
| `SCL` | `D6` (GPIO12) | I2C clock |
| `SDA` | `D5` (GPIO14) | I2C data |

## Build & Flash

```powershell
cd mrpc\firmware\d1-mini-lux

# Build only
python -m platformio run

# Flash over USB
python -m platformio run -t upload

# Subsequent OTA updates (once on Wi-Fi)
python -m platformio run -e d1-mini-lux-ota -t upload
```

On first boot without saved Wi-Fi credentials, MRPC brings up its configuration AP/web UI on port `80` (same as other MRPC nodes).

## MRPC Services

- `LivingRoomLux/lux` -> smoothed lux reading (`float`), or error `"sensor_unavailable"` until the first valid sample.
- `LivingRoomLux/status` -> JSON object:
  - `ok` (`bool`)
  - `lux` (`float`, EMA-smoothed)
  - `rawLux` (`float`, latest `VEML_LUX_AUTO` sample)
  - `als` (`int`, raw ALS count)
  - `white` (`int`, raw white channel count)
  - `frameBrightness` (`int`, suggested `0..10` Samsung Frame Art Mode brightness using a log curve up to ~500 lux)
  - `tvReady` (`bool`, Frame TV art channel connected and ready)
  - `tvArtModeOn` (`bool`, last reported `get_artmode_status`)
  - `lastSentBrightness` (`int`, last confirmed `set_brightness` value, or `-1` if unsynced)
- `LivingRoomLux/curve` -> current lux-to-brightness curve and timing config (`{ minLux, maxLux, minBrightness, maxBrightness, gamma, syncIntervalMs, sampleIntervalMs, emaAlpha }`).
- `LivingRoomLux/set_curve` -> updates any subset of those fields, persists in `MRPC::settings()` (EEPROM), triggers an immediate TV sync, and returns the updated config.

## Direct Frame TV Sync

Once connected to Wi-Fi, the firmware connects directly to `FRAME_TV_HOST:FRAME_TV_PORT` (defaults: `192.168.1.203:8001`, plain `ws://`, no TLS or token required on the `com.samsung.art-app` channel). Every `FRAME_TV_SYNC_INTERVAL_MS` (`5000` ms), it queries `get_artmode_status` and sends `set_brightness` when Art Mode is `on` and the target brightness has changed.
