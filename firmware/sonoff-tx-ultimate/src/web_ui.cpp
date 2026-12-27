#include "web_ui.h"
#include <mrpc.h>

static SwitchController *ctrl = nullptr;

static String htmlEscape(const char *s) {
    String out;
    for (; s && *s; s++) {
        if (*s == '&') out += "&amp;";
        else if (*s == '<') out += "&lt;";
        else if (*s == '>') out += "&gt;";
        else if (*s == '"') out += "&quot;";
        else out += *s;
    }
    return out;
}

static void handleDashboard() {
    MRPC::MRPCWebServer &srv = MRPC::web_server();
    const SwitchConfig &cfg = ctrl->config();

    String html;
    html.reserve(2600);
    html += "<!doctype html><html><head><meta charset='utf-8'>"
            "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            "<title>TX Ultimate MRPC</title>"
            "<style>"
            "body{background:#161819;color:#dadde1;font-family:system-ui,sans-serif;margin:0;padding:18px;max-width:640px}"
            "h1,h2{color:#f1f3f5;margin:0 0 8px}"
            ".card{background:#242729;border:1px solid #33383b;border-top:3px solid #3f8946;border-radius:12px;padding:14px;margin:14px 0}"
            "label{display:block;font-size:13px;color:#9aa0a6;margin-top:8px}"
            "input[type=text],input[type=number]{width:100%;box-sizing:border-box;background:#161819;color:#f1f3f5;border:1px solid #3a3f44;border-radius:8px;padding:8px;margin-top:3px}"
            ".row{display:flex;gap:8px;flex-wrap:wrap;margin-top:8px}"
            "button,a.btn{background:#285c31;color:#f1f3f5;border:1px solid #3f8946;border-radius:8px;padding:8px 12px;text-decoration:none;cursor:pointer;font-size:14px}"
            "button.off{background:#1b1d1e;border-color:#3a3f44}"
            ".muted{color:#9aa0a6;font-size:12px}"
            "</style></head><body>";

    html += "<h1>" + htmlEscape(ConfigStore::primaryAlias().c_str()) + "</h1>";
    html += "<div class='muted'>UUID: " + String(MRPC::guid().chars) + " &bull; IP: " + MRPC::local_ip().toString() + "</div>";

    html += "<div class='card'><h2>Live Controls</h2><div class='row'>";
    for (uint8_t i = 0; i < cfg.gangCount; i++) {
        int8_t r = cfg.relayMap[i];
        if (ctrl->isDirectRelayZone(i)) {
            bool relay = ctrl->isRelayOn((uint8_t)r);
            html += "<a class='btn" + String(relay ? "" : " off") + "' href='/action?tap=" + String(i) + "'>"
                 + String(i + 1) + ": Relay " + String(r + 1) + (relay ? " [ON]" : " [OFF]") + "</a>";
        } else {
            bool on = ctrl->isGangOn(i);
            html += "<a class='btn" + String(on ? "" : " off") + "' href='/action?tap=" + String(i) + "'>"
                 + String(i + 1) + ": " + htmlEscape(cfg.targets[i]) + (on ? " [ON]" : " [OFF]") + "</a>";
            if (r >= 0 && r < BoardPins::MAX_GANGS) {
                bool relay = ctrl->isRelayOn((uint8_t)r);
                html += "<a class='btn" + String(relay ? "" : " off") + "' href='/action?relay=" + String(r) + "'>"
                     + "R" + String(r + 1) + (relay ? " ON" : " OFF") + "</a>";
            }
        }
    }
    html += "</div><div class='row'>"
            "<a class='btn off' href='/action?dim=down'>Dim -</a>"
            "<span style='padding:8px'>Level: " + String((int)roundf(ctrl->currentDimLevel() * 100)) + "%</span>"
            "<a class='btn' href='/action?dim=up'>Dim +</a>"
            "</div></div>";

    html += "<div class='card'><h2>Switch Config</h2><form method='POST' action='/config'>";
    html += "<label>Alias (primary MRPC name)</label><input type='text' name='alias' value='" + htmlEscape(ConfigStore::primaryAlias().c_str()) + "'>";
    html += "<label>Gang Count (1-4)</label><input type='number' min='1' max='4' name='gang_count' value='" + String(cfg.gangCount) + "'>";
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        html += "<label>Zone " + String(i + 1) + " Target</label><input type='text' name='t" + String(i) + "' value='" + htmlEscape(cfg.targets[i]) + "'>";
        html += "<label>Zone " + String(i + 1) + " Physical Relay (-1 = none, 0-3 = R1-R4)</label><input type='number' min='-1' max='3' name='r" + String(i) + "' value='" + String(cfg.relayMap[i]) + "'>";
    }
    html += "<label>On/Off Service</label><input type='text' name='on_service' value='" + htmlEscape(cfg.onService) + "'>";
    html += "<label>Dim Target (blank = all remote zones)</label><input type='text' name='dim_target' value='" + htmlEscape(cfg.dimTarget) + "'>";
    html += "<label>Dim Service</label><input type='text' name='dim_service' value='" + htmlEscape(cfg.dimService) + "'>";
    html += "<label>Dim Step (0.02 - 0.50)</label><input type='text' name='dim_step' value='" + String(cfg.dimStep, 2) + "'>";
    html += "<label>Long Press Relay Toggle (ms)</label><input type='number' min='500' max='10000' name='long_press_ms' value='" + String(cfg.longPressMs) + "'>";
    html += "<label>LED Brightness (8 - 255)</label><input type='number' min='8' max='255' name='led_brightness' value='" + String(cfg.ledBrightness) + "'>";
    html += "<label><input type='checkbox' name='detached_mode' value='1'" + String(cfg.detachedMode ? " checked" : "") + "> Detached Relay Mode (keep relay ON, tap sends MRPC, 2s hold toggles relay)</label>";
    html += "<label><input type='checkbox' name='invert_zones' value='1'" + String(cfg.invertZones ? " checked" : "") + "> Invert Touch Zones (top/bottom)</label>";
    html += "<label><input type='checkbox' name='invert_swipe' value='1'" + String(cfg.invertSwipe ? " checked" : "") + "> Invert Swipe Up/Down</label>";
    html += "<label><input type='checkbox' name='nightlight' value='1'" + String(cfg.nightlight ? " checked" : "") + "> Nightlight Idle Glow</label>";
    html += "<br><button type='submit'>Save Config</button></form></div>";

    html += "<div class='row'>"
            "<a class='btn off' href='/wifi'>WiFi Setup</a>"
            "<a class='btn off' href='/update'>OTA Firmware Upload</a>"
            "</div></body></html>";

    srv.send(200, "text/html", html);
}

static void handleAction() {
    MRPC::MRPCWebServer &srv = MRPC::web_server();
    if (srv.has_arg("tap")) {
        ctrl->tapGang((uint8_t)srv.arg("tap").toInt());
    } else if (srv.has_arg("relay")) {
        ctrl->toggleRelay((uint8_t)srv.arg("relay").toInt());
    } else if (srv.has_arg("dim")) {
        ctrl->stepDim(srv.arg("dim") == "up");
    }
    srv.redirect("/");
}

static void handleConfigPost() {
    MRPC::MRPCWebServer &srv = MRPC::web_server();
    SwitchConfig &cfg = ctrl->mutableConfig();

    if (srv.has_arg("alias")) {
        String alias = srv.arg("alias");
        alias.trim();
        if (alias.length() > 0) {
            MRPC::settings()["aliases"].free_parsed();
            Json::Array &arr = *new Json::Array();
            arr.append(alias);
            MRPC::settings()["aliases"] = arr;
        }
    }
    if (srv.has_arg("gang_count")) {
        int g = srv.arg("gang_count").toInt();
        if (g >= 1 && g <= BoardPins::MAX_GANGS) cfg.gangCount = (uint8_t)g;
    }
    for (uint8_t i = 0; i < BoardPins::MAX_GANGS; i++) {
        String key = "t" + String(i);
        if (srv.has_arg(key.c_str())) {
            String val = srv.arg(key.c_str());
            val.trim();
            if (val.length() > 0) {
                strncpy(cfg.targets[i], val.c_str(), sizeof(cfg.targets[i]) - 1);
                cfg.targets[i][sizeof(cfg.targets[i]) - 1] = 0;
            }
        }
        String rkey = "r" + String(i);
        if (srv.has_arg(rkey.c_str())) {
            int r = srv.arg(rkey.c_str()).toInt();
            cfg.relayMap[i] = (r >= 0 && r < BoardPins::MAX_GANGS) ? (int8_t)r : -1;
        }
    }
    if (srv.has_arg("on_service") && srv.arg("on_service").length() > 0) {
        strncpy(cfg.onService, srv.arg("on_service").c_str(), sizeof(cfg.onService) - 1);
        cfg.onService[sizeof(cfg.onService) - 1] = 0;
    }
    if (srv.has_arg("dim_target")) {
        strncpy(cfg.dimTarget, srv.arg("dim_target").c_str(), sizeof(cfg.dimTarget) - 1);
        cfg.dimTarget[sizeof(cfg.dimTarget) - 1] = 0;
    }
    if (srv.has_arg("dim_service") && srv.arg("dim_service").length() > 0) {
        strncpy(cfg.dimService, srv.arg("dim_service").c_str(), sizeof(cfg.dimService) - 1);
        cfg.dimService[sizeof(cfg.dimService) - 1] = 0;
    }
    if (srv.has_arg("dim_step")) {
        cfg.dimStep = constrain(srv.arg("dim_step").toFloat(), 0.02f, 0.50f);
    }
    if (srv.has_arg("long_press_ms")) {
        cfg.longPressMs = (uint16_t)constrain((int)srv.arg("long_press_ms").toInt(), 500, 10000);
    }
    if (srv.has_arg("led_brightness")) {
        cfg.ledBrightness = (uint8_t)constrain((int)srv.arg("led_brightness").toInt(), 8, 255);
    }
    cfg.detachedMode = srv.has_arg("detached_mode");
    cfg.invertZones = srv.has_arg("invert_zones");
    cfg.invertSwipe = srv.has_arg("invert_swipe");
    cfg.nightlight = srv.has_arg("nightlight");

    ctrl->saveAndApplyConfig();
    srv.redirect("/");
}

void WebUI::registerRoutes(SwitchController &controller) {
    ctrl = &controller;
    MRPC::MRPCWebServer &srv = MRPC::web_server();
    srv.on_get("/", handleDashboard);
    srv.on_get("/action", handleAction);
    srv.on_post("/config", handleConfigPost);
}
