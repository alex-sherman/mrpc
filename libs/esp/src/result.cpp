#include "mrpc.h"
#include "result.h"

using namespace MRPC;

void Result::resolve(Json::Value value, bool success) {
    if (this->completed) return;
    this->completed = true;
    this->success = success;
    this->retries_left = 0;
    if (this->packet_buf) {
        free(this->packet_buf);
        this->packet_buf = nullptr;
        this->packet_len = 0;
    }
    if (this->callback) {
        this->callback(value, success, data);
    }
}
void Result::when(Callback callback, Json::Value data) {
    this->data = data;
    this->callback = callback;
}
void Result::cleanup() {
    if (this->packet_buf) {
        free(this->packet_buf);
        this->packet_buf = nullptr;
        this->packet_len = 0;
    }
    this->callback = nullptr;
    this->retries_left = 0;
}
