#include <Arduino.h>
#include <ArduinoOTA.h>
#include <ESP8266mDNS.h>
#include <WebSocketsClient.h>
#include <Wire.h>
#include <Adafruit_VEML7700.h>
#include <math.h>
#include <stdio.h>
#include <string.h>
#include <mrpc.h>

#ifndef LUX_DEFAULT_ALIAS
#define LUX_DEFAULT_ALIAS "LivingRoomLux"
#endif

#ifndef LUX_SAMPLE_INTERVAL_MS
#define LUX_SAMPLE_INTERVAL_MS 500UL
#endif

#ifndef LUX_EMA_ALPHA
#define LUX_EMA_ALPHA 0.25f
#endif

#ifndef FRAME_TV_HOST
#define FRAME_TV_HOST "192.168.1.203"
#endif

#ifndef FRAME_TV_PORT
#define FRAME_TV_PORT 8001
#endif

#ifndef FRAME_TV_SYNC_INTERVAL_MS
#define FRAME_TV_SYNC_INTERVAL_MS 5000UL
#endif

// base64("LivingRoomLux")
static constexpr const char *FRAME_TV_WS_PATH =
    "/api/v2/channels/com.samsung.art-app?name=TGl2aW5nUm9vbUx1eA==";

// Direct plug-in pinout along the 3V3..D5 header (3Vo pin clipped/skipped so D8 stays LOW at boot):
// VIN -> 3V3, 3Vo -> (skip D8), GND -> D7 (GPIO13), SCL -> D6 (GPIO12), SDA -> D5 (GPIO14).
static constexpr int SENSOR_GND_PIN = D7;
static constexpr int I2C_SCL_PIN = D6;
static constexpr int I2C_SDA_PIN = D5;

static Adafruit_VEML7700 veml;
static WebSocketsClient tvWs;

static bool sensorOk = false;
static bool hasReading = false;
static bool otaInitialized = false;
static bool tvWsStarted = false;
static bool tvReady = false;
static bool tvArtModeOn = false;

static unsigned long lastSampleMs = 0;
static unsigned long lastTvSyncMs = 0;
static unsigned int tvReqSeq = 0;
static int lastSentBrightness = -1;
static int pendingBrightness = -1;
static bool hasSentWarmth = false;
static bool hasPendingWarmth = false;
static int lastSentWarmth = 0;
static int pendingWarmth = 0;
static char lastArtModeReqId[16] = "";
static char lastSetBrightReqId[16] = "";
static char lastSetWarmthReqId[16] = "";

static float rawLux = 0.0f;
static float smoothedLux = 0.0f;
static uint16_t rawAls = 0;
static uint16_t rawWhite = 0;

static constexpr uint8_t VEML_GAINS[] = {
    VEML7700_GAIN_1_8, VEML7700_GAIN_1_4, VEML7700_GAIN_1, VEML7700_GAIN_2
};
static constexpr uint8_t VEML_ITS[] = {
    VEML7700_IT_25MS, VEML7700_IT_50MS, VEML7700_IT_100MS,
    VEML7700_IT_200MS, VEML7700_IT_400MS, VEML7700_IT_800MS
};
static constexpr uint16_t VEML_IT_MS[] = { 25, 50, 100, 200, 400, 800 };
static constexpr float VEML_GAIN_VALS[] = { 0.125f, 0.25f, 1.0f, 2.0f };
static uint8_t vemlGainIdx = 2; // GAIN_1
static uint8_t vemlItIdx = 2;   // IT_100MS
static unsigned long vemlSettleMs = 0;

static void configureVemlRange(uint8_t gainIdx, uint8_t itIdx, unsigned long now) {
    vemlGainIdx = gainIdx;
    vemlItIdx = itIdx;
    veml.setGain(VEML_GAINS[gainIdx]);
    veml.setIntegrationTime(VEML_ITS[itIdx], false);
    // Non-blocking settle wait: 2x integration time after a range change.
    vemlSettleMs = now + 2UL * VEML_IT_MS[itIdx];
}

struct LuxCurve {
    float minLux = 0.5f;
    float maxLux = 500.0f;
    int minBrightness = 0;
    int maxBrightness = 10;
    float gamma = 1.0f;
    float warmMaxLux = 41.0f;
    int warmAtMin = 5;
    int warmAtMax = 0;
    unsigned int syncIntervalMs = FRAME_TV_SYNC_INTERVAL_MS;
    unsigned int sampleIntervalMs = LUX_SAMPLE_INTERVAL_MS;
    float emaAlpha = LUX_EMA_ALPHA;
};

static LuxCurve curve;

static bool readFloat(Json::Value &v, float &out) {
    if (v.isFloat()) {
        float f = v.asFloat();
        if (!isfinite(f)) {
            return false;
        }
        out = f;
        return true;
    }
    if (v.isInt()) {
        out = (float)v.asInt();
        return true;
    }
    return false;
}

static bool readInt(Json::Value &v, int &out) {
    if (v.isInt()) {
        out = v.asInt();
        return true;
    }
    if (v.isFloat()) {
        float f = v.asFloat();
        if (!isfinite(f)) {
            return false;
        }
        out = (int)lroundf(f);
        return true;
    }
    return false;
}

static int clampInt(int v, int lo, int hi) {
    if (v < lo) {
        return lo;
    }
    if (v > hi) {
        return hi;
    }
    return v;
}

static float clampFloat(float v, float lo, float hi) {
    if (isnan(v)) {
        return lo;
    }
    if (v < lo) {
        return lo;
    }
    if (v > hi) {
        return hi;
    }
    return v;
}

static void applyCurveObject(Json::Object &obj) {
    float f = 0.0f;
    int i = 0;
    if (obj.has("minLux") && readFloat(obj["minLux"], f)) {
        curve.minLux = clampFloat(f, 0.0f, 100000.0f);
    }
    if (obj.has("maxLux") && readFloat(obj["maxLux"], f)) {
        curve.maxLux = clampFloat(f, 0.1f, 100000.0f);
    }
    if (curve.maxLux <= curve.minLux) {
        curve.maxLux = curve.minLux + 1.0f;
    }
    if (obj.has("minBrightness") && readInt(obj["minBrightness"], i)) {
        curve.minBrightness = clampInt(i, 0, 10);
    }
    if (obj.has("maxBrightness") && readInt(obj["maxBrightness"], i)) {
        curve.maxBrightness = clampInt(i, 0, 10);
    }
    if (obj.has("gamma") && readFloat(obj["gamma"], f)) {
        curve.gamma = clampFloat(f, 0.1f, 5.0f);
    }
    if (obj.has("warmMaxLux") && readFloat(obj["warmMaxLux"], f)) {
        curve.warmMaxLux = clampFloat(f, 0.1f, 100000.0f);
    }
    if (curve.warmMaxLux <= curve.minLux) {
        curve.warmMaxLux = curve.minLux + 1.0f;
    }
    if (obj.has("warmAtMin") && readInt(obj["warmAtMin"], i)) {
        curve.warmAtMin = clampInt(i, -5, 5);
    }
    if (obj.has("warmAtMax") && readInt(obj["warmAtMax"], i)) {
        curve.warmAtMax = clampInt(i, -5, 5);
    }
    if (obj.has("syncIntervalMs") && readInt(obj["syncIntervalMs"], i)) {
        curve.syncIntervalMs = (unsigned int)clampInt(i, 500, 300000);
    }
    if (obj.has("sampleIntervalMs") && readInt(obj["sampleIntervalMs"], i)) {
        curve.sampleIntervalMs = (unsigned int)clampInt(i, 100, 60000);
    }
    if (obj.has("emaAlpha") && readFloat(obj["emaAlpha"], f)) {
        curve.emaAlpha = clampFloat(f, 0.01f, 1.0f);
    }
}

static Json::Object *buildCurveObject() {
    Json::Object *obj = new Json::Object();
    (*obj)["minLux"] = curve.minLux;
    (*obj)["maxLux"] = curve.maxLux;
    (*obj)["minBrightness"] = curve.minBrightness;
    (*obj)["maxBrightness"] = curve.maxBrightness;
    (*obj)["gamma"] = curve.gamma;
    (*obj)["warmMaxLux"] = curve.warmMaxLux;
    (*obj)["warmAtMin"] = curve.warmAtMin;
    (*obj)["warmAtMax"] = curve.warmAtMax;
    (*obj)["syncIntervalMs"] = curve.syncIntervalMs;
    (*obj)["sampleIntervalMs"] = curve.sampleIntervalMs;
    (*obj)["emaAlpha"] = curve.emaAlpha;
    return obj;
}

static void loadCurveSettings() {
    Json::Object &root = MRPC::settings();
    if (root.has("luxCurve") && root["luxCurve"].isObject()) {
        applyCurveObject(root["luxCurve"].asObject());
    }
}

static void saveCurveSettings() {
    Json::Object &root = MRPC::settings();
    if (root.has("luxCurve")) {
        root["luxCurve"].free_parsed();
    }
    root["luxCurve"] = buildCurveObject();
    MRPC::save_settings();
}

// Logarithmic mapping from room lux to Samsung Frame Art Mode brightness (0..10).
static int luxToFrameBrightness(float lux) {
    if (lux <= curve.minLux) {
        return curve.minBrightness;
    }
    if (lux >= curve.maxLux) {
        return curve.maxBrightness;
    }
    float lo = curve.minLux > 0.01f ? curve.minLux : 0.01f;
    float logMin = log10f(lo);
    float logMax = log10f(curve.maxLux);
    float t = (log10f(lux) - logMin) / (logMax - logMin);
    t = clampFloat(t, 0.0f, 1.0f);
    if (curve.gamma != 1.0f) {
        t = powf(t, curve.gamma);
    }
    float scaled = (float)curve.minBrightness + t * (float)(curve.maxBrightness - curve.minBrightness);
    return clampInt((int)lroundf(scaled), 0, 10);
}

// Logarithmic mapping from room lux to Samsung Frame Art Mode color temperature (-5..5).
// Anchored at curve.minLux (warmAtMin, default 5) down to warmMaxLux (warmAtMax, default 0).
static int luxToFrameWarmth(float lux) {
    if (lux <= curve.minLux) {
        return clampInt(curve.warmAtMin, -5, 5);
    }
    if (lux >= curve.warmMaxLux) {
        return clampInt(curve.warmAtMax, -5, 5);
    }
    float lo = curve.minLux > 0.01f ? curve.minLux : 0.01f;
    float hi = curve.warmMaxLux > lo ? curve.warmMaxLux : lo + 1.0f;
    float logMin = log10f(lo);
    float logMax = log10f(hi);
    float t = clampFloat((log10f(lux) - logMin) / (logMax - logMin), 0.0f, 1.0f);
    float scaled = (float)curve.warmAtMin + t * (float)(curve.warmAtMax - curve.warmAtMin);
    return clampInt((int)lroundf(scaled), -5, 5);
}

static void pollSensor() {
    unsigned long now = millis();
    if (now - lastSampleMs < curve.sampleIntervalMs) {
        return;
    }
    if (sensorOk && (long)(now - vemlSettleMs) < 0) {
        return;
    }
    lastSampleMs = now;

    if (!sensorOk) {
        sensorOk = veml.begin(&Wire);
        if (!sensorOk) {
            return;
        }
        configureVemlRange(vemlGainIdx, vemlItIdx, now);
        Serial.println("VEML7700 detected");
        return;
    }

    uint16_t als = veml.readALS(false);
    uint16_t white = veml.readWhite(false);

    // Non-blocking auto-range: adjust at most one step per sample without delay().
    if (als <= 100 && (vemlGainIdx < 3 || vemlItIdx < 5)) {
        if (vemlGainIdx < 3) {
            configureVemlRange(vemlGainIdx + 1, vemlItIdx, now);
        } else {
            configureVemlRange(vemlGainIdx, vemlItIdx + 1, now);
        }
        return;
    }
    if (als > 10000 && (vemlItIdx > 0 || vemlGainIdx > 0)) {
        if (vemlItIdx > 0) {
            configureVemlRange(vemlGainIdx, vemlItIdx - 1, now);
        } else {
            configureVemlRange(vemlGainIdx - 1, vemlItIdx, now);
        }
        return;
    }

    rawAls = als;
    rawWhite = white;
    // Matches Adafruit_VEML7700::computeLux() (private in v2.1.6).
    float res = 0.0036f * (800.0f / VEML_IT_MS[vemlItIdx]) * (2.0f / VEML_GAIN_VALS[vemlGainIdx]);
    float lux = res * (float)als;
    if (als > 100) {
        lux = (((6.0135e-13f * lux - 9.3924e-9f) * lux + 8.1488e-5f) * lux + 1.0023f) * lux;
    }
    rawLux = lux;

    if (isnan(rawLux) || rawLux < 0.0f) {
        return;
    }

    if (!hasReading) {
        smoothedLux = rawLux;
        hasReading = true;
    } else {
        smoothedLux += curve.emaAlpha * (rawLux - smoothedLux);
    }
}

static void setupOtaOnce() {
    if (otaInitialized || !MRPC::is_connected()) {
        return;
    }

    MDNS.begin(LUX_DEFAULT_ALIAS);
    MDNS.addService("http", "tcp", 80);

    ArduinoOTA.setHostname(LUX_DEFAULT_ALIAS);
    ArduinoOTA.onError([](ota_error_t error) {
        Serial.printf("OTA Error[%u]\n", error);
    });
    ArduinoOTA.begin();

    otaInitialized = true;
    Serial.printf("OTA ready: %s.local (%s)\n", LUX_DEFAULT_ALIAS, MRPC::local_ip().toString().c_str());
}

static void sendArtRequest(const char *innerJson) {
    String payload;
    payload.reserve(strlen(innerJson) + 128);
    payload += "{\"method\":\"ms.channel.emit\",\"params\":{\"event\":\"art_app_request\",\"to\":\"host\",\"data\":\"";
    for (const char *p = innerJson; *p != '\0'; ++p) {
        if (*p == '"' || *p == '\\') {
            payload += '\\';
        }
        payload += *p;
    }
    payload += "\"}}";
    tvWs.sendTXT(payload);
}

static void requestArtModeStatus() {
    if (!tvReady) {
        return;
    }
    snprintf(lastArtModeReqId, sizeof(lastArtModeReqId), "m%u", ++tvReqSeq);
    char inner[96];
    snprintf(
        inner,
        sizeof(inner),
        "{\"request\":\"get_artmode_status\",\"id\":\"%s\",\"request_id\":\"%s\"}",
        lastArtModeReqId,
        lastArtModeReqId);
    sendArtRequest(inner);
}

static void sendSetBrightness(int value) {
    if (!tvReady) {
        return;
    }
    snprintf(lastSetBrightReqId, sizeof(lastSetBrightReqId), "b%u", ++tvReqSeq);
    pendingBrightness = value;
    char inner[112];
    snprintf(
        inner,
        sizeof(inner),
        "{\"request\":\"set_brightness\",\"value\":%d,\"id\":\"%s\",\"request_id\":\"%s\"}",
        value,
        lastSetBrightReqId,
        lastSetBrightReqId);
    sendArtRequest(inner);
}

static void sendSetWarmth(int value) {
    if (!tvReady) {
        return;
    }
    int clamped = clampInt(value, -5, 5);
    snprintf(lastSetWarmthReqId, sizeof(lastSetWarmthReqId), "w%u", ++tvReqSeq);
    pendingWarmth = clamped;
    hasPendingWarmth = true;
    char inner[120];
    snprintf(
        inner,
        sizeof(inner),
        "{\"request\":\"set_color_temperature\",\"value\":%d,\"id\":\"%s\",\"request_id\":\"%s\"}",
        clamped,
        lastSetWarmthReqId,
        lastSetWarmthReqId);
    sendArtRequest(inner);
}

static void resetTvTargets() {
    lastSentBrightness = -1;
    pendingBrightness = -1;
    hasSentWarmth = false;
    hasPendingWarmth = false;
    lastSetBrightReqId[0] = '\0';
    lastSetWarmthReqId[0] = '\0';
}

static bool hasReqId(const char *inner, const char *reqId) {
    if (reqId[0] == '\0') {
        return false;
    }
    char needle[24];
    snprintf(needle, sizeof(needle), "\"%s\"", reqId);
    return strstr(inner, needle) != nullptr;
}

static void handleTvTextMessage(const char *msg) {
    if (strstr(msg, "ms.channel.ready") != nullptr) {
        tvReady = true;
        resetTvTargets();
        lastTvSyncMs = 0;
        Serial.println("Frame TV art channel ready");
        requestArtModeStatus();
        return;
    }

    if (strstr(msg, "d2d_service_message") == nullptr) {
        return;
    }

    // Unescape the nested "data" JSON string lightly so quote matching is straightforward.
    String unescaped;
    unescaped.reserve(strlen(msg));
    for (const char *p = msg; *p != '\0'; ++p) {
        if (*p == '\\' && (p[1] == '"' || p[1] == '\\')) {
            ++p;
        }
        unescaped += *p;
    }
    const char *inner = unescaped.c_str();

    if (hasReqId(inner, lastArtModeReqId)) {
        if (strstr(inner, "\"value\":\"on\"") != nullptr) {
            tvArtModeOn = true;
            if (sensorOk && hasReading) {
                int target = luxToFrameBrightness(smoothedLux);
                if (target != lastSentBrightness) {
                    Serial.printf("Art mode on (lux=%.1f) -> brightness %d\n", smoothedLux, target);
                    sendSetBrightness(target);
                }
                int targetWarmth = luxToFrameWarmth(smoothedLux);
                if (!hasSentWarmth || targetWarmth != lastSentWarmth) {
                    Serial.printf("Art mode on (lux=%.1f) -> warmth %d\n", smoothedLux, targetWarmth);
                    sendSetWarmth(targetWarmth);
                }
            }
        } else if (strstr(inner, "\"value\":\"off\"") != nullptr) {
            tvArtModeOn = false;
            resetTvTargets();
        }
        lastArtModeReqId[0] = '\0';
        return;
    }

    if (hasReqId(inner, lastSetBrightReqId)) {
        if (pendingBrightness >= 0) {
            lastSentBrightness = pendingBrightness;
            Serial.printf("Frame TV brightness confirmed: %d\n", lastSentBrightness);
        }
        pendingBrightness = -1;
        lastSetBrightReqId[0] = '\0';
        return;
    }

    if (hasReqId(inner, lastSetWarmthReqId)) {
        if (hasPendingWarmth) {
            lastSentWarmth = pendingWarmth;
            hasSentWarmth = true;
            Serial.printf("Frame TV warmth confirmed: %d\n", lastSentWarmth);
        }
        hasPendingWarmth = false;
        lastSetWarmthReqId[0] = '\0';
    }
}

static void onTvWsEvent(WStype_t type, uint8_t *payload, size_t length) {
    switch (type) {
        case WStype_DISCONNECTED:
            Serial.println("Frame TV disconnected");
            tvReady = false;
            tvArtModeOn = false;
            resetTvTargets();
            lastArtModeReqId[0] = '\0';
            break;
        case WStype_ERROR:
            Serial.printf("Frame TV WS error (len=%u)\n", (unsigned int)length);
            break;
        case WStype_CONNECTED:
            Serial.printf("Frame TV WS connected (%s:%d)\n", FRAME_TV_HOST, FRAME_TV_PORT);
            break;
        case WStype_TEXT:
            if (payload != nullptr && length > 0) {
                handleTvTextMessage(reinterpret_cast<const char *>(payload));
            }
            break;
        default:
            break;
    }
}

static void startTvClientOnce() {
    if (tvWsStarted || !MRPC::is_connected()) {
        return;
    }
    // Pass empty protocol: default "arduino" makes Samsung TV drop the WS handshake.
    tvWs.begin(FRAME_TV_HOST, FRAME_TV_PORT, FRAME_TV_WS_PATH, "");
    tvWs.onEvent(onTvWsEvent);
    tvWs.setReconnectInterval(10000);
    tvWsStarted = true;
    Serial.printf("Frame TV WS connecting to ws://%s:%d%s\n", FRAME_TV_HOST, FRAME_TV_PORT, FRAME_TV_WS_PATH);
}

static void pollTvSync() {
    if (!tvWsStarted) {
        return;
    }
    tvWs.loop();

    if (!tvReady || !sensorOk || !hasReading) {
        return;
    }
    unsigned long now = millis();
    if (now - lastTvSyncMs < curve.syncIntervalMs) {
        return;
    }
    lastTvSyncMs = now;
    requestArtModeStatus();
}

static Json::Value luxService(Json::Value &arg, bool &success) {
    (void)arg;
    if (!sensorOk || !hasReading) {
        success = false;
        return "sensor_unavailable";
    }
    return smoothedLux;
}

static Json::Value statusService(Json::Value &arg, bool &success) {
    (void)arg;
    (void)success;
    Json::Object *obj = new Json::Object();
    (*obj)["ok"] = sensorOk && hasReading;
    (*obj)["lux"] = smoothedLux;
    (*obj)["rawLux"] = rawLux;
    (*obj)["als"] = (unsigned int)rawAls;
    (*obj)["white"] = (unsigned int)rawWhite;
    (*obj)["frameBrightness"] = luxToFrameBrightness(smoothedLux);
    (*obj)["frameWarmth"] = luxToFrameWarmth(smoothedLux);
    (*obj)["tvReady"] = tvReady;
    (*obj)["tvArtModeOn"] = tvArtModeOn;
    (*obj)["lastSentBrightness"] = lastSentBrightness;
    if (hasSentWarmth) {
        (*obj)["lastSentWarmth"] = lastSentWarmth;
    }
    return obj;
}

static Json::Value curveService(Json::Value &arg, bool &success) {
    (void)arg;
    (void)success;
    return buildCurveObject();
}

static Json::Value setCurveService(Json::Value &arg, bool &success) {
    if (!arg.isObject()) {
        success = false;
        return "expected_object";
    }
    applyCurveObject(arg.asObject());
    saveCurveSettings();
    resetTvTargets();
    lastTvSyncMs = 0;
    Serial.printf("Curve updated: minLux=%.2f maxLux=%.2f minB=%d maxB=%d gamma=%.2f warmMaxLux=%.2f warmAtMin=%d warmAtMax=%d sync=%ums sample=%ums alpha=%.2f\n",
        curve.minLux, curve.maxLux, curve.minBrightness, curve.maxBrightness,
        curve.gamma, curve.warmMaxLux, curve.warmAtMin, curve.warmAtMax,
        curve.syncIntervalMs, curve.sampleIntervalMs, curve.emaAlpha);
    return buildCurveObject();
}

void setup() {
    Serial.begin(115200);
    pinMode(SENSOR_GND_PIN, OUTPUT);
    digitalWrite(SENSOR_GND_PIN, LOW);
    Wire.begin(I2C_SDA_PIN, I2C_SCL_PIN);

    sensorOk = veml.begin(&Wire);
    if (sensorOk) {
        configureVemlRange(vemlGainIdx, vemlItIdx, millis());
    }
    Serial.printf("VEML7700 init: %s\n", sensorOk ? "ok" : "not found (will retry)");

    MRPC::set_hostname(LUX_DEFAULT_ALIAS);
    MRPC::init(50123);
    loadCurveSettings();
    MRPC::create_service("lux", &luxService);
    MRPC::create_service("status", &statusService);
    MRPC::create_service("curve", &curveService);
    MRPC::create_service("set_curve", &setCurveService);

    Serial.printf("d1-mini-lux MRPC ready (alias=%s)\n", LUX_DEFAULT_ALIAS);
}

void loop() {
    MRPC::poll();
    pollSensor();
    setupOtaOnce();
    startTvClientOnce();
    pollTvSync();
    if (otaInitialized) {
        ArduinoOTA.handle();
    }
}
