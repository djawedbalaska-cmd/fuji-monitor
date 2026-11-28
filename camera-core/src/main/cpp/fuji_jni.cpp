// JNI bridge to the pinned MIT libfuji / Apache-2.0 libpict sources.
// No code is copied from GPL projects; all calls below are against the pinned headers.
#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdarg>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

extern "C" {
#include <libpict.h>
#include <fuji.h>
#include <fujiptp.h>
}

// Defined in libfuji/lib/fuji.c (not exported in fuji.h).
extern "C" void fuji_ptp_close(struct PtpRuntime *r);

namespace {

constexpr const char *kTag = "fujimonitor_jni";
constexpr const char *kClientName = "FujiMonitor";
constexpr uint32_t kMaxJpegBytes = 8u * 1024u * 1024u;
constexpr uint32_t kMaxDimension = 8192u;

// Property codes copied by value from the pinned libpict/libfuji headers.
struct PropertyEntry {
    int code;
    const char *name;
};
constexpr PropertyEntry kProperties[] = {
    {0x5007, "APERTURE"},          // PTP_DPC_FNumber (ptp.h)
    {0xD240, "SHUTTER"},           // PTP_DPC_FUJI_ShutterSpeed2 (fujiptp.h)
    {0xD02A, "ISO"},               // PTP_DPC_FUJI_ExposureIndex (fujiptp.h)
    {0xD178, "WHITE_BALANCE"},     // PTP_DPC_FUJI_LiveViewWhiteBalance (fujiptp.h)
    {0xD001, "FILM_SIMULATION"},   // PTP_DPC_FUJI_FilmSimulation (fujiptp.h)
};
constexpr int kFocusPointProperty = 0xD347; // PTP_DPC_FUJI_FocusPoint (fujiptp.h)

struct FujiSession {
    explicit FujiSession(PtpRuntime *runtime) : runtime(runtime) {}
    PtpRuntime *runtime;
    std::unordered_map<int, int> cached_properties;
    bool cache_initialized = false;
};

// Process-wide handle table. Every JNI entry point holds this mutex for its whole
// lifetime, which also serialises access to libpict's global PTP runtime state.
std::mutex g_mutex;
std::unordered_map<jlong, std::unique_ptr<FujiSession>> g_sessions;
std::atomic<jlong> g_next_handle{1};

void log_info(const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_INFO, kTag, fmt, args);
    va_end(args);
}

void log_warn(const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_WARN, kTag, fmt, args);
    va_end(args);
}

void throw_java(JNIEnv *env, const std::string &message) {
    jclass exception = env->FindClass("java/lang/IllegalStateException");
    if (exception != nullptr) env->ThrowNew(exception, message.c_str());
}

uint32_t read_be32(const uint8_t *p) {
    return (uint32_t(p[0]) << 24) | (uint32_t(p[1]) << 16) | (uint32_t(p[2]) << 8) | uint32_t(p[3]);
}

uint32_t read_le32(const uint8_t *p) {
    return uint32_t(p[0]) | (uint32_t(p[1]) << 8) | (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}

std::string error_message(const char *what, int rc) {
    return std::string(what) + " (code " + std::to_string(rc) + ")";
}

// ptpip_video_read returns 0 when the non-blocking video socket has no data yet.
bool read_video_exact(PtpRuntime *runtime, uint8_t *out, uint32_t length) {
    uint32_t offset = 0;
    while (offset < length) {
        int received = ptpip_video_read(runtime, out + offset, length - offset);
        if (received <= 0) return false;
        offset += static_cast<uint32_t>(received);
    }
    return true;
}

FujiSession *find_session(jlong handle) {
    auto it = g_sessions.find(handle);
    return it == g_sessions.end() ? nullptr : it->second.get();
}

void destroy_session(std::unique_ptr<FujiSession> session) {
    PtpRuntime *runtime = session->runtime;
    if (runtime != nullptr && fuji_get(runtime) != nullptr &&
        fuji_get(runtime)->opened_liveview_sockets) {
        int rc = fuji_end_liveview(runtime);
        if (rc != 0) log_warn("fuji_end_liveview failed: %d", rc);
    }
    ptpip_device_close(runtime);
    fuji_ptp_close(runtime);
}

int send_plain(PtpRuntime *runtime, uint16_t opcode, uint32_t *params, unsigned int param_count) {
    struct PtpCommand cmd = {};
    cmd.code = opcode;
    cmd.param_length = param_count;
    for (unsigned int i = 0; i < param_count && i < 5; ++i) cmd.params[i] = params[i];
    ptp_mutex_lock(runtime);
    int rc = ptp_send(runtime, &cmd);
    ptp_mutex_unlock(runtime);
    return rc;
}

void append_json_string(std::string &json, const char *name, int value) {
    char number[32];
    snprintf(number, sizeof(number), "%X", static_cast<unsigned int>(value));
    json += "\"";
    json += name;
    json += "\":\"";
    json += number;
    json += "\"";
}

} // namespace

// libpict/libfuji frontend callbacks (app.h + libpict.h). Wi-Fi mode never uses
// downloads, galleries or USB, so these are intentionally inert.
extern "C" {

void app_send_cam_name(struct PtpRuntime *, const char *name) {
    log_info("Camera: %s", name == nullptr ? "?" : name);
}
void app_update_storage_info(struct PtpRuntime *) {}
void app_print(struct PtpRuntime *, char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_INFO, kTag, fmt, args);
    va_end(args);
}
void app_report_download_speed(struct PtpRuntime *, long, size_t) {}
int app_check_thread_cancel(struct PtpRuntime *) { return 0; }
int plat_update_object_info(struct PtpRuntime *, int, const struct PtpObjectInfo *) { return 0; }
int app_ptp_download_file(struct PtpRuntime *, struct PtpObjectInfo *, int, unsigned int, int) { return 0; }
int app_queue_file_for_download(struct PtpRuntime *, int) { return 0; }
int fuji_discovery_check_cancel(struct PtpRuntime *) { return 1; }

void ptp_verbose_log(struct PtpRuntime *, const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_DEBUG, kTag, fmt, args);
    va_end(args);
}
void ptp_error_log(struct PtpRuntime *, const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_ERROR, kTag, fmt, args);
    va_end(args);
}
__attribute__((noreturn)) void ptp_panic(const char *fmt, ...) {
    va_list args;
    va_start(args, fmt);
    __android_log_vprint(ANDROID_LOG_FATAL, kTag, fmt, args);
    va_end(args);
    abort();
}

JNIEXPORT jlong JNICALL
Java_com_fujimonitor_core_wifi_JniFujiNative_open(
    JNIEnv *env, jobject, jstring jhost, jint controlPort, jint eventPort, jint streamPort) {
    std::lock_guard<std::mutex> lock(g_mutex);

    // libfuji opens the event/video sockets itself using these pinned constants.
    if (eventPort != FUJI_EVENT_IP_PORT || streamPort != FUJI_LIVEVIEW_IP_PORT) {
        throw_java(env, "libfuji only supports event port 55741 and stream port 55742");
        return 0;
    }

    const char *host = env->GetStringUTFChars(jhost, nullptr);
    if (host == nullptr) {
        throw_java(env, "Camera host could not be read");
        return 0;
    }
    const std::string host_copy(host);
    env->ReleaseStringUTFChars(jhost, host);

    PtpRuntime *runtime = fuji_ptp_new(PTP_IP_USB);
    if (runtime == nullptr || fuji_get(runtime) == nullptr) {
        throw_java(env, "Could not allocate a Fuji PTP session");
        return 0;
    }
    fuji_get(runtime)->transport = FUJI_FEATURE_WIRELESS_COMM;
    strncpy(fuji_get(runtime)->ip_address, host_copy.c_str(),
            sizeof(fuji_get(runtime)->ip_address) - 1);

    if (ptpip_connect(runtime, host_copy.c_str(), controlPort, 0) != 0) {
        const std::string message = "Cannot reach camera at " + host_copy + ":" +
            std::to_string(controlPort);
        fuji_ptp_close(runtime);
        throw_java(env, message);
        return 0;
    }

    struct PtpFujiInitResp response = {};
    int rc = ptpip_fuji_connect_handshake(runtime, kClientName, &response);
    if (rc == PTP_RUNTIME_ERR) {
        // The camera rejects unregistered clients until the user accepts the
        // pairing prompt ("(OK) CHANGE" in the Fuji Wi-Fi menu).
        fuji_ptp_close(runtime);
        throw_java(env,
            "Camera rejected pairing. Please reconnect after approving the pairing prompt on the camera");
        return 0;
    }
    if (rc != 0) {
        fuji_ptp_close(runtime);
        throw_java(env, error_message("Fuji handshake failed", rc));
        return 0;
    }

    rc = fuji_setup(runtime, kClientName);
    if (rc != 0) {
        fuji_ptp_close(runtime);
        throw_java(env, error_message("Fuji setup failed", rc));
        return 0;
    }

    rc = fuji_config_liveview(runtime);
    if (rc != 0) {
        fuji_ptp_close(runtime);
        throw_java(env, error_message("Could not start Fuji liveview", rc));
        return 0;
    }

    const jlong id = g_next_handle.fetch_add(1);
    g_sessions.emplace(id, std::unique_ptr<FujiSession>(new FujiSession(runtime)));
    log_info("Opened Fuji Wi-Fi session %lld", static_cast<long long>(id));
    return id;
}

JNIEXPORT jbyteArray JNICALL
Java_com_fujimonitor_core_wifi_JniFujiNative_readFrame(JNIEnv *env, jobject, jlong handle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    FujiSession *session = find_session(handle);
    if (session == nullptr || session->runtime == nullptr ||
        !fuji_get(session->runtime)->opened_liveview_sockets) {
        return nullptr;
    }

    uint8_t header[18] = {};
    if (!read_video_exact(session->runtime, header, sizeof(header))) return nullptr;

    // Task-specified layout: big-endian width at 4, height at 8, JPEG length at 12.
    uint32_t width = read_be32(header + 4);
    uint32_t height = read_be32(header + 8);
    uint32_t jpeg_length = read_be32(header + 12);

    // libfuji's own reader documents a total little-endian packet length at offset 0
    // with the remaining header fields zeroed. Accept that variant as a fallback so
    // the transport works with either observed X-series header layout.
    const uint32_t packet_length = read_le32(header);
    if (jpeg_length == 0 && packet_length >= sizeof(header)) {
        jpeg_length = packet_length - static_cast<uint32_t>(sizeof(header));
    }
    if ((width != 0 && (width == 0 || width > kMaxDimension)) ||
        (height != 0 && (height == 0 || height > kMaxDimension)) ||
        jpeg_length == 0 || jpeg_length > kMaxJpegBytes) {
        log_warn("Invalid liveview header: %ux%u len=%u", width, height, jpeg_length);
        return nullptr;
    }

    std::vector<uint8_t> jpeg(jpeg_length);
    if (!read_video_exact(session->runtime, jpeg.data(), jpeg_length)) return nullptr;

    jbyteArray result = env->NewByteArray(static_cast<jsize>(jpeg.size()));
    if (result == nullptr) return nullptr;
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(jpeg.size()),
                            reinterpret_cast<const jbyte *>(jpeg.data()));
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_fujimonitor_core_wifi_JniFujiNative_readEvent(JNIEnv *env, jobject, jlong handle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    FujiSession *session = find_session(handle);
    if (session == nullptr || session->runtime == nullptr) return nullptr;

    if (fuji_get_events(session->runtime) != 0) return nullptr;

    PtpRuntime *runtime = session->runtime;
    std::string json = "{";
    bool first = true;
    ptp_mutex_lock(runtime);
    for (const PropertyEntry &entry : kProperties) {
        if (ptp_get_prop_value(runtime, entry.code) != 0) continue;
        const int value = ptp_parse_prop_value(runtime);
        auto cached = session->cached_properties.find(entry.code);
        const bool changed = !session->cache_initialized || cached == session->cached_properties.end() ||
            cached->second != value;
        session->cached_properties[entry.code] = value;
        if (!changed) continue;
        if (!first) json += ",";
        append_json_string(json, entry.name, value);
        first = false;
    }
    ptp_mutex_unlock(runtime);
    session->cache_initialized = true;
    if (first) return nullptr;
    json += "}";
    return env->NewStringUTF(json.c_str());
}

JNIEXPORT void JNICALL
Java_com_fujimonitor_core_wifi_JniFujiNative_nativeSendCommand(
    JNIEnv *env, jobject, jlong handle, jint opcode, jbyteArray jpayload) {
    std::lock_guard<std::mutex> lock(g_mutex);
    FujiSession *session = find_session(handle);
    if (session == nullptr || session->runtime == nullptr) {
        throw_java(env, "Camera is not connected");
        return;
    }
    PtpRuntime *runtime = session->runtime;
    const jsize payload_size = env->GetArrayLength(jpayload);
    std::vector<uint8_t> payload(payload_size);
    if (payload_size > 0) {
        env->GetByteArrayRegion(jpayload, 0, payload_size, reinterpret_cast<jbyte *>(payload.data()));
    }
    if (env->ExceptionCheck()) return;

    int rc = 0;
    switch (opcode) {
        case PTP_OC_InitiateCapture: {
            uint32_t params[2] = {0, 0};
            rc = send_plain(runtime, PTP_OC_InitiateCapture, params, 2);
            break;
        }
        case PTP_OC_FUJI_InitiateMovieCapture:
            rc = send_plain(runtime, PTP_OC_FUJI_InitiateMovieCapture, nullptr, 0);
            break;
        case PTP_OC_FUJI_TerminateMovieCapture:
            rc = send_plain(runtime, PTP_OC_FUJI_TerminateMovieCapture, nullptr, 0);
            break;
        case kFocusPointProperty:
            ptp_mutex_lock(runtime);
            rc = ptp_set_prop_value_data(runtime, kFocusPointProperty, payload.data(), payload.size());
            ptp_mutex_unlock(runtime);
            break;
        default: {
            bool known_property = false;
            for (const PropertyEntry &entry : kProperties) {
                if (entry.code != opcode) continue;
                known_property = true;
                break;
            }
            if (!known_property || payload.size() < sizeof(uint32_t)) {
                throw_java(env, std::string("Unsupported libfuji opcode 0x") +
                                [opcode]() { char b[16]; snprintf(b, sizeof(b), "%X", opcode); return std::string(b); }() +
                                " or malformed payload");
                return;
            }
            const int value = static_cast<int>(read_le32(payload.data()));
            ptp_mutex_lock(runtime);
            rc = ptp_set_prop_value(runtime, opcode, value);
            ptp_mutex_unlock(runtime);
            break;
        }
    }

    if (rc != 0) throw_java(env, error_message("Camera rejected command", rc));
}

JNIEXPORT void JNICALL
Java_com_fujimonitor_core_wifi_JniFujiNative_close(JNIEnv *, jobject, jlong handle) {
    std::lock_guard<std::mutex> lock(g_mutex);
    auto it = g_sessions.find(handle);
    if (it == g_sessions.end()) return;
    destroy_session(std::move(it->second));
    g_sessions.erase(it);
}

} // extern "C"
