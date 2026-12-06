#include "mrpc.h"

#ifdef ARDUINO_ARCH_ESP32
#include <WiFi.h>
#include <WebServer.h>
#include <HTTPUpdateServer.h>
static WebServer _webserver(80);
static HTTPUpdateServer httpUpdater;
#endif
#ifdef ARDUINO_ARCH_ESP8266
#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <ESP8266HTTPUpdateServer.h>
static ESP8266WebServer _webserver(80);
static ESP8266HTTPUpdateServer httpUpdater;
#endif

using namespace MRPC;

static void handleWifiForm() {
    Serial.println("Scanning networks");
    int wifi_count = WiFi.scanNetworks();
    Serial.println("Scan done");
    String response =
    "<html><body style='background:#161819;color:#dadde1;font-family:sans-serif;padding:24px'>"
    "<h2>MRPC WiFi Setup</h2>"
    "<form action=\"/connect\" method=\"get\">"
    "<label>SSID:</label><br>"
    "<select name=\"ssid\">";

    for(int i = 0; i < wifi_count; i++) {
        response += "<option value=\"" + WiFi.SSID(i) + "\">" + WiFi.SSID(i) + "</option>\n";
    }
    response +=
    "</select><br><br>"
    "<label>Password:</label><br>"
    "<input type=\"password\" name=\"password\"><br><br>"
    "<label>Mesh SSID (optional):</label><br>"
    "<input type=\"text\" name=\"mesh_ssid\"><br><br>"
    "<label>Mesh Password (optional):</label><br>"
    "<input type=\"text\" name=\"mesh_password\"><br><br>"
    "<input type=\"submit\" value=\"Connect\">"
    "</form>"
    "<p><a style='color:#0cce61' href='/update'>Firmware OTA Update</a></p>"
    "</body></html>";
    _webserver.send(200, "text/html", response);
}

static void handleReset() {
    reset_settings();
    _webserver.send(200, "text/plain", "Resetting settings...");
    delay(200);
    ESP.restart();
}

static void handleConnect() {
    if(_webserver.hasArg("ssid") && _webserver.hasArg("password")) {
        Json::Object &wifi_settings = settings()["wifi"].asObject();
        wifi_settings["ssid"] = _webserver.arg("ssid");
        wifi_settings["password"] = _webserver.arg("password");
        if (_webserver.arg("mesh_ssid").length() > 0) {
            wifi_settings["mesh_ssid"] = _webserver.arg("mesh_ssid");
            wifi_settings["mesh_password"] = _webserver.arg("mesh_password");
        }
        save_settings();
        _webserver.send(200, "text/html", "Successfully saved settings. Rebooting...");
        delay(200);
        ESP.restart();
    } else {
        _webserver.send(400, "text/html", "Missing ssid or password");
    }
}

void MRPCWebServer::init(bool register_default_root) {
    if (register_default_root) {
        _webserver.on("/", HTTP_GET, handleWifiForm);
    }
    _webserver.on("/wifi", HTTP_GET, handleWifiForm);
    _webserver.on("/connect", HTTP_GET, handleConnect);
    _webserver.on("/reset", HTTP_GET, handleReset);

    httpUpdater.setup(&_webserver);
    _webserver.begin();
}

void MRPCWebServer::poll() {
    _webserver.handleClient();
}

void MRPCWebServer::on_get(const char *path, WebHandler handler) {
    _webserver.on(path, HTTP_GET, handler);
}

void MRPCWebServer::on_post(const char *path, WebHandler handler) {
    _webserver.on(path, HTTP_POST, handler);
}

bool MRPCWebServer::has_arg(const char *name) {
    return _webserver.hasArg(name);
}

String MRPCWebServer::arg(const char *name) {
    return _webserver.arg(name);
}

void MRPCWebServer::send(int code, const char *content_type, const String &content) {
    _webserver.send(code, content_type, content);
}

void MRPCWebServer::redirect(const char *location) {
    _webserver.sendHeader("Location", location);
    _webserver.send(303, "text/plain", "");
}
