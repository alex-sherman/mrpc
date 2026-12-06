#pragma once

#include <Arduino.h>

namespace MRPC {

typedef void (*WebHandler)();

class MRPCWebServer {
public:
    void init(bool register_default_root = true);
    void poll();
    void on_get(const char *path, WebHandler handler);
    void on_post(const char *path, WebHandler handler);
    bool has_arg(const char *name);
    String arg(const char *name);
    void send(int code, const char *content_type, const String &content);
    void redirect(const char *location);
};

}
