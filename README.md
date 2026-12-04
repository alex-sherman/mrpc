# MRPC Monorepo

MRPC (Mesh RPC) is a lightweight JSON-over-UDP broadcast messaging framework for controlling smart home and embedded devices on a local network.

## Repository Structure

| Path | Description |
|---|---|
| [`spec/`](spec/README.md) | MRPC protocol specification (nodes, messages, paths, matching rules) |
| [`apps/android/`](apps/android/) | **Enlight** Android control app (`com.fewsteet.enlight`) |
| [`libs/android/`](libs/android/) | Java & Android MRPC client libraries (`:mrpc-java`, `:mrpc-android`) |
| [`libs/node/`](libs/node/) | Node.js MRPC client, CLI (`call`), and Matter-to-MRPC bridge (`bridge` + `Dockerfile`) |
| [`libs/python/`](libs/python/) | Python MRPC library |
| [`libs/esp/`](libs/esp/) | Embedded ESP8266/ESP32 MRPC library |
| [`libs/embedded-json/`](libs/embedded-json/) | Lightweight JSON parser/serializer for embedded targets |

## Quick Start

- **Android app (`apps/android`)**:
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
  $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
  cd apps/android
  .\gradlew.bat assembleDebug
  ```
- **Node.js Matter bridge (`libs/node`)**:
  ```bash
  cd libs/node
  npm install
  npm run bridge -- --storage-path=.data --log-level=INFO
  ```
