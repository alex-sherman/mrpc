#include <Arduino.h>
#include <ArduinoOTA.h>
#include <ESPmDNS.h>
#include <mrpc.h>

#include "config_store.h"
#include "switch_controller.h"
#include "web_ui.h"

static SwitchController controller;
static bool otaInitialized = false;

static void setupOtaOnce() {
    if (otaInitialized || !MRPC::is_connected()) return;

    String host = ConfigStore::hostname();
    MDNS.begin(host.c_str());
    MDNS.addService("http", "tcp", 80);

    ArduinoOTA.setHostname(host.c_str());
    ArduinoOTA.onStart([]() {
        controller.setOtaProgress(0);
    });
    ArduinoOTA.onProgress([](unsigned int progress, unsigned int total) {
        if (total > 0) {
            controller.setOtaProgress((uint8_t)((progress * 100U) / total));
        }
    });
    ArduinoOTA.onError([](ota_error_t error) {
        Serial.printf("OTA Error[%u]\n", error);
    });
    ArduinoOTA.begin();

    otaInitialized = true;
    Serial.printf("OTA ready: %s.local (%s)\n", host.c_str(), MRPC::local_ip().toString().c_str());
}

void setup() {
    Serial.begin(115200);
    delay(50);

    MRPC::set_hostname(TX_DEFAULT_ALIAS);
    MRPC::init(50123, false);
    controller.init();
    WebUI::registerRoutes(controller);

    Serial.printf("Sonoff TX Ultimate MRPC ready (%u-gang, alias=%s)\n",
                  controller.config().gangCount,
                  ConfigStore::primaryAlias().c_str());
}

void loop() {
    MRPC::poll();
    controller.poll();
    setupOtaOnce();
    if (otaInitialized) {
        ArduinoOTA.handle();
    }
    delay(2);
}
