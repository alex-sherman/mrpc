# Sonoff TX Ultimate MRPC Firmware (`T5-2C-120` / `T5-4C-120`)

Unified ESP32 MRPC firmware for US 120-type Sonoff TX Ultimate wall switches in detached relay mode.

## Features
- **Single parameterized codebase** for both **T5-4C-120** (4-gang) and **T5-2C-120** (2-gang) via `TX_GANG_COUNT` (and runtime `config` override).
- **Direct Relay + Configurable Remote Zones (default)**:
  - Default `relay_map` is `[0, -1, -1, -1]` with `detached_mode = false`.
  - **Zone 1 (Top)**: pure physical relay toggle for **Relay 1 (`GPIO18`)** — tapping toggles Relay 1 directly with no outgoing MRPC RPCs (and the switch exposes a `light` MRPC service so Enlight / Matter can still control Relay 1 remotely).
  - **Lower zones** (Zones 2–4 on `T5-4C-120`, Zone 2 on `T5-2C-120`): purely configurable MRPC buttons that toggle `<target>.<on_service>` on tap. Unused relays (`GPIO17`, `GPIO27`, `GPIO23`) stay **OFF**.
  - Optional `detached_mode = true` (in Web UI or MRPC `config`) switches mapped relays to detached mode (relay stays ON at boot, tap sends MRPC, 2s hold toggles relay).
- **Swipe dimming**:
  - **Swipe up / down**: adjusts shared `dimLevel` (`±0.15`, clamped `0.05..1.00`), turns **ON** any remote MRPC lights on the switch that are currently off, and sends `<target>.<dim_service>` (default `level`) to all remote MRPC zones (skips the direct-relay top zone).
  - **Multi-touch**: toggles ambient nightlight LED glow.
- **OTA Updates**:
  - **ArduinoOTA** (`<hostname>.local`, port 3232)
  - **Web OTA** at `http://<ip>/update`
- **Web Dashboard** at `http://<ip>/` for live testing, target mapping, orientation (`invert_zones`, `invert_swipe`), and Wi-Fi setup (`/wifi`).

## Hardware Pinout (US `T5-2C-120` / `T5-4C-120`)
- Relays 1–4: `GPIO18`, `GPIO17`, `GPIO27`, `GPIO23`
- Touch MCU (`CA51F353S3`): `GPIO19` (ESP32 TX), `GPIO22` (ESP32 RX) @ `115200` baud; `GPIO5` active-LOW touch power enable
- WS2812B edge ring: `GPIO13` (`32` LEDs, `GRB`)
- Status LED: `GPIO33`
- Vibration motor: `GPIO21`
- I2S PA power: `GPIO26` (held `LOW`)

## Build & Flash (PlatformIO)

> **Safety:** Disconnect AC mains completely before connecting a 3.3V USB-to-TTL adapter (`3.3V`, `GND`, `TX<->RX`, `GPIO0` tied to `GND` during boot).

```powershell
# Build both variants
python -m platformio run -e t5-4c-120
python -m platformio run -e t5-2c-120

# Initial serial flash (set your COM port or let pio auto-detect)
python -m platformio run -e t5-4c-120 -t upload
python -m platformio run -e t5-2c-120 -t upload

# Subsequent Wi-Fi OTA updates
python -m platformio run -e t5-4c-120-ota -t upload
python -m platformio run -e t5-2c-120-ota -t upload --upload-port 192.168.1.xxx
```

## First-Boot Wi-Fi & Configuration
1. On first boot (no Wi-Fi configured), the switch starts an AP named `MRPC <LAST4>` (password: `password`) at `192.168.1.1`.
2. Open `http://192.168.1.1/wifi` (or call `wifi(["SSID","PASSWORD"])` via USB serial `115200` baud) to connect to your Wi-Fi network.
3. Once connected, open `http://<switch-ip>/` or use MRPC services (`gang`, `dim`, `relay`, `config`, `alias`, `info`).
