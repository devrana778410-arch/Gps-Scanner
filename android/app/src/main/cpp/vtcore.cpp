#include <jni.h>
#include <arpa/inet.h>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <netdb.h>
#include <poll.h>
#include <string>
#include <sys/socket.h>
#include <sys/types.h>
#include <unistd.h>
#include <atomic>
#include <vector>

#include "sha256.h"
#include "secrets_generated.h"

namespace {

std::atomic<uint32_t> g_integrity_state{0};
constexpr uint32_t INTEGRITY_MAGIC = 0x5A93C41Bu;

std::string decode_secret(int id) {
    if (g_integrity_state.load(std::memory_order_acquire) != INTEGRITY_MAGIC) {
        return {};
    }
    const auto* entry = find_secret_entry(id);
    if (!entry || entry->len == 0) return {};

    uint8_t master[32];
    for (int j = 0; j < 32; ++j) {
        master[j] = K_PART_A[j] ^ K_PART_B[j] ^ static_cast<uint8_t>((j * 0x5D + 0xA3) & 0xFF);
    }

    std::string out(entry->len, '\0');
    for (uint16_t i = 0; i < entry->len; ++i) {
        uint8_t mask = master[(i * 7 + static_cast<uint32_t>(entry->id) * 13) & 31] ^
                       static_cast<uint8_t>((i * 29 + entry->salt) & 0xFF);
        out[i] = static_cast<char>(entry->data[i] ^ mask);
    }
    vtsec::wipe_bytes(master, sizeof(master));
    return out;
}

#ifndef VT_DEBUG_BUILD
bool is_tracer_attached() {
    FILE* f = fopen("/proc/self/status", "r");
    if (!f) return false;
    char line[256];
    bool traced = false;
    while (fgets(line, sizeof(line), f)) {
        if (strncmp(line, "TracerPid:", 10) == 0) {
            long pid = strtol(line + 10, nullptr, 10);
            if (pid > 0) traced = true;
            break;
        }
    }
    fclose(f);
    return traced;
}
#endif

bool verify_apk_signature(JNIEnv* env, jobject context) {
    if (!context) return false;

    jclass ctxCls = env->GetObjectClass(context);
    if (!ctxCls) return false;
    jmethodID getPm = env->GetMethodID(ctxCls, "getPackageManager", "()Landroid/content/pm/PackageManager;");
    jmethodID getPkg = env->GetMethodID(ctxCls, "getPackageName", "()Ljava/lang/String;");
    if (!getPm || !getPkg) return false;

    jobject pm = env->CallObjectMethod(context, getPm);
    jstring pkgName = static_cast<jstring>(env->CallObjectMethod(context, getPkg));
    if (env->ExceptionCheck() || !pm || !pkgName) {
        env->ExceptionClear();
        return false;
    }

    jclass buildVerCls = env->FindClass("android/os/Build$VERSION");
    jfieldID sdkFid = env->GetStaticFieldID(buildVerCls, "SDK_INT", "I");
    jint sdkInt = env->GetStaticIntField(buildVerCls, sdkFid);

    jclass pmCls = env->GetObjectClass(pm);
    jmethodID getPkgInfo = env->GetMethodID(pmCls, "getPackageInfo", "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;");
    const jint flag = (sdkInt >= 28) ? 0x08000000 : 64; // GET_SIGNING_CERTIFICATES vs GET_SIGNATURES
    jobject pkgInfo = env->CallObjectMethod(pm, getPkgInfo, pkgName, flag);
    if (env->ExceptionCheck() || !pkgInfo) {
        env->ExceptionClear();
        return false;
    }

    jclass pkgInfoCls = env->GetObjectClass(pkgInfo);
    jobjectArray sigArray = nullptr;

    if (sdkInt >= 28) {
        jfieldID siFid = env->GetFieldID(pkgInfoCls, "signingInfo", "Landroid/content/pm/SigningInfo;");
        jobject signingInfo = env->GetObjectField(pkgInfo, siFid);
        if (signingInfo) {
            jclass siCls = env->GetObjectClass(signingInfo);
            jmethodID getSigs = env->GetMethodID(siCls, "getApkContentsSigners", "()[Landroid/content/pm/Signature;");
            sigArray = static_cast<jobjectArray>(env->CallObjectMethod(signingInfo, getSigs));
        }
    } else {
        jfieldID sigFid = env->GetFieldID(pkgInfoCls, "signatures", "[Landroid/content/pm/Signature;");
        sigArray = static_cast<jobjectArray>(env->GetObjectField(pkgInfo, sigFid));
    }

    if (env->ExceptionCheck() || !sigArray || env->GetArrayLength(sigArray) <= 0) {
        env->ExceptionClear();
        return false;
    }

    jobject sigObj = env->GetObjectArrayElement(sigArray, 0);
    jclass sigCls = env->GetObjectClass(sigObj);
    jmethodID toByteArray = env->GetMethodID(sigCls, "toByteArray", "()[B");
    jbyteArray certBytes = static_cast<jbyteArray>(env->CallObjectMethod(sigObj, toByteArray));
    if (env->ExceptionCheck() || !certBytes) {
        env->ExceptionClear();
        return false;
    }

    jsize certLen = env->GetArrayLength(certBytes);
    jbyte* rawCert = env->GetByteArrayElements(certBytes, nullptr);
    uint8_t hash[32];
    vtsec::Sha256Ctx sha;
    vtsec::sha256_init(&sha);
    vtsec::sha256_update(&sha, reinterpret_cast<const uint8_t*>(rawCert), static_cast<size_t>(certLen));
    vtsec::sha256_final(&sha, hash);
    env->ReleaseByteArrayElements(certBytes, rawCert, JNI_ABORT);

    static const char hex[] = "0123456789ABCDEF";
    std::string actualHex;
    actualHex.reserve(64);
    for (int i = 0; i < 32; ++i) {
        actualHex.push_back(hex[(hash[i] >> 4) & 0x0F]);
        actualHex.push_back(hex[hash[i] & 0x0F]);
    }
    vtsec::wipe_bytes(hash, sizeof(hash));

    // Temporarily authorize secret decode solely to read EXPECTED_CERT_SHA256
    g_integrity_state.store(INTEGRITY_MAGIC, std::memory_order_release);
    std::string expectedHex = decode_secret(SEC_EXPECTED_CERT_SHA256);
    bool match = (!expectedHex.empty() && actualHex == expectedHex);
    vtsec::wipe_bytes(&expectedHex[0], expectedHex.size());
    vtsec::wipe_bytes(&actualHex[0], actualHex.size());

    if (!match) {
        g_integrity_state.store(0, std::memory_order_release);
    }
    return match;
}

std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* p = env->GetStringUTFChars(s, nullptr);
    if (!p) return {};
    std::string res(p);
    env->ReleaseStringUTFChars(s, p);
    return res;
}

void format_utc(long epoch_ms, char out_date[9], char out_time[7], char out_dt[15]) {
    time_t sec = static_cast<time_t>(epoch_ms / 1000LL);
    struct tm tm_utc;
    gmtime_r(&sec, &tm_utc);
    snprintf(out_date, 9, "%02d%02d%04d", tm_utc.tm_mday, tm_utc.tm_mon + 1, tm_utc.tm_year + 1900);
    snprintf(out_time, 7, "%02d%02d%02d", tm_utc.tm_hour, tm_utc.tm_min, tm_utc.tm_sec);
    snprintf(out_dt, 15, "%s%s", out_date, out_time);
}

std::string format_coord_3_6(double val) {
    double a = fabs(val);
    long long int_part = static_cast<long long>(a);
    long long frac_part = llround((a - static_cast<double>(int_part)) * 1000000.0);
    if (frac_part >= 1000000LL) {
        int_part += 1;
        frac_part -= 1000000LL;
    }
    char buf[32];
    snprintf(buf, sizeof(buf), "%03lld.%06lld", int_part, frac_part);
    return std::string(buf);
}

void wipe_str(std::string& s) {
    if (!s.empty()) vtsec::wipe_bytes(&s[0], s.size());
    s.clear();
}

std::string build_ais_packet(
    int preset_id,
    int packet_kind,
    const std::string& imei,
    const std::string& vehicle_reg,
    double lat,
    double lon,
    int seq_num,
    long epoch_ms
) {
    const auto* preset = find_preset_entry(preset_id);
    if (!preset) return {};

    char date_str[9], time_str[7], dt_str[15];
    format_utc(epoch_ms, date_str, time_str, dt_str);

    std::string vendor = decode_secret(SEC_VENDOR);
    std::string reg = vehicle_reg.empty() ? decode_secret(SEC_DEFAULT_REG) : vehicle_reg;
    std::string out;
    out.reserve(512);

    if (preset->profile == 2) {
        // CGM ROADRPA
        std::string hdr = decode_secret(SEC_HDR_NRM);
        std::string op_road = decode_secret(SEC_ID_ROADRPA);
        std::string fw = decode_secret(SEC_FW_CGM);
        std::string airtel = decode_secret(SEC_OP_AIRTEL_CASE);
        std::string cell = decode_secret(SEC_CELL_CGM);

        char num_buf[96];
        snprintf(num_buf, sizeof(num_buf), ",%02d,L,", seq_num);
        char latlon[128];
        snprintf(latlon, sizeof(latlon), "%.6f,N,%.6f,E,0.0,247.54,50,39.1,0.70,0.40,", fabs(lat), fabs(lon));

        out = hdr + "," + op_road + "," + fw + ",NR" + num_buf + imei + "," + reg + ",1," +
              date_str + "," + time_str + "," + latlon + airtel +
              ",1,1,28.0,5.6,0,C,23,404,98," + cell + ",00,0000,0000,1100,00,010672,44.290,44.640,2963.767,()*";

        uint8_t xor_val = 0;
        for (unsigned char c : out) xor_val ^= c;
        char hex_xor[4];
        snprintf(hex_xor, sizeof(hex_xor), "%02X", xor_val);
        out += hex_xor;

        if (preset->use_hmac) {
            std::string hkey = decode_secret(SEC_HMAC_KEY);
            std::string sig = vtsec::hmac_sha256_hex(hkey, out);
            wipe_str(hkey);
            out += "," + sig;
            wipe_str(sig);
        }
        out.push_back('\n');

        wipe_str(hdr); wipe_str(op_road); wipe_str(fw); wipe_str(airtel); wipe_str(cell);
    } else if (preset->profile == 1 || (preset->profile == 3 && preset->psdn_use_nmp)) {
        // GPCB / PSDN ($NMP)
        std::string hdr = decode_secret(SEC_HDR_NMP);
        std::string fw = decode_secret(SEC_FW_GPCB);
        std::string airtel = decode_secret(SEC_OP_AIRTEL_UPPER);
        std::string cell = decode_secret(SEC_CELL_GPCB);
        std::string c_lat = format_coord_3_6(lat);
        std::string c_lon = format_coord_3_6(lon);

        out = hdr + "," + vendor + "," + fw + ",NR,01,L," + imei + "," + reg + ",1," +
              date_str + "," + time_str + "," + c_lat + ",N," + c_lon + ",E,0.0,247.54,46,136.7,0.7,0.4," +
              airtel + ",0,1,25.8,4.0,0,C,13,404,05," + cell + ",00,001994,0.80,0.00,0,(0,0,0)*";

        wipe_str(hdr); wipe_str(fw); wipe_str(airtel); wipe_str(cell);
    } else if (preset->profile == 3) {
        // PSDN ONTC ($NRM)
        std::string hdr = decode_secret(SEC_HDR_NRM);
        std::string id_psdn = decode_secret(SEC_ID_PSDN);
        std::string fw = decode_secret(SEC_FW_PSDN);
        std::string airtel = decode_secret(SEC_OP_AIRTEL_LOWER);
        std::string cell = decode_secret(SEC_CELL_PSDN);
        std::string tail = decode_secret(SEC_PSDN_TAIL);
        std::string c_lat = format_coord_3_6(lat);
        std::string c_lon = format_coord_3_6(lon);

        out = hdr + "," + id_psdn + "," + fw + ",NR,01,L," + imei + "," + reg + ",1," +
              date_str + "," + time_str + "," + c_lat + ",N," + c_lon + ",E,0.1,000.00,17,0044.98,1.00,0.59," +
              airtel + ",0,1,26.0,4.0,0,O,16,404,98," + cell + ",0.000,0.000,002421,0.140,-,1.0,0,0," + tail;

        wipe_str(hdr); wipe_str(id_psdn); wipe_str(fw); wipe_str(airtel); wipe_str(cell); wipe_str(tail);
    } else {
        // VLTD ($PVT / $LGN / $HEL / $EPB)
        std::string fw = decode_secret(SEC_FW_VLTD);
        if (packet_kind == 1) {
            std::string hdr = decode_secret(SEC_HDR_LGN);
            std::string proto = decode_secret(SEC_STR_AIS140);
            char buf[96];
            snprintf(buf, sizeof(buf), ",%09.6f,%09.6f,*", lat, lon);
            out = hdr + "," + reg + "," + imei + "," + fw + "," + proto + buf;
            wipe_str(hdr); wipe_str(proto);
        } else if (packet_kind == 2) {
            std::string hdr = decode_secret(SEC_HDR_HEL);
            out = hdr + "," + vendor + "," + fw + "," + imei + ",100,20,8,10,180,0000,00*";
            wipe_str(hdr);
        } else if (packet_kind == 3 || packet_kind == 4) {
            std::string hdr = decode_secret(SEC_HDR_EPB);
            std::string mode = (packet_kind == 3) ? "EMR" : "SEM";
            char latlon[96];
            snprintf(latlon, sizeof(latlon), "%.7f,N,%.7f,E,000.0,0.0,000.0,G,", lat, lon);
            char seqb[32];
            snprintf(seqb, sizeof(seqb), ",+910000000000,*,%08d", seq_num);
            out = hdr + "," + mode + "," + imei + ",NM," + dt_str + ",A," + latlon + reg + seqb;
            wipe_str(hdr);
        } else {
            std::string hdr = decode_secret(SEC_HDR_PVT);
            std::string airtel = decode_secret(SEC_OP_AIRTEL_UPPER);
            std::string cell = decode_secret(SEC_CELL_VLTD);
            char latlon[128];
            snprintf(latlon, sizeof(latlon), "%.7f,N,%.7f,E,000.0,247.54,37,20.940,0.75,0.46,", lat, lon);
            char seqb[24];
            snprintf(seqb, sizeof(seqb), ",0001,00,%06d,D3*", seq_num);
            out = hdr + "," + vendor + "," + fw + ",NR,1,L," + imei + "," + reg + ",1," +
                  date_str + "," + time_str + "," + latlon + airtel + ",0,1,12.5,4.2,0,O,27,404,51," + cell + seqb;
            wipe_str(hdr); wipe_str(airtel); wipe_str(cell);
        }
        wipe_str(fw);
    }

    wipe_str(vendor);
    wipe_str(reg);
    return out;
}

int connect_tcp_native(const std::string& host, int port, int connect_timeout_ms, int io_timeout_ms) {
    char port_str[16];
    snprintf(port_str, sizeof(port_str), "%d", port);

    struct addrinfo hints{};
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;

    struct addrinfo* res = nullptr;
    if (getaddrinfo(host.c_str(), port_str, &hints, &res) != 0 || !res) {
        return -10;
    }

    int sock_fd = -1;
    for (struct addrinfo* p = res; p != nullptr; p = p->ai_next) {
        int fd = socket(p->ai_family, p->ai_socktype, p->ai_protocol);
        if (fd < 0) continue;

        int flags = fcntl(fd, F_GETFL, 0);
        if (flags >= 0) fcntl(fd, F_SETFL, flags | O_NONBLOCK);

        int rc = connect(fd, p->ai_addr, p->ai_addrlen);
        if (rc == 0) {
            if (flags >= 0) fcntl(fd, F_SETFL, flags);
            sock_fd = fd;
            break;
        }
        if (errno == EINPROGRESS) {
            struct pollfd pfd{};
            pfd.fd = fd;
            pfd.events = POLLOUT;
            int pr = poll(&pfd, 1, connect_timeout_ms);
            if (pr > 0) {
                int so_err = 0;
                socklen_t len = sizeof(so_err);
                if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &so_err, &len) == 0 && so_err == 0) {
                    if (flags >= 0) fcntl(fd, F_SETFL, flags);
                    sock_fd = fd;
                    break;
                }
            }
        }
        close(fd);
    }

    freeaddrinfo(res);
    if (sock_fd < 0) return -11;

    struct timeval tv{};
    tv.tv_sec = io_timeout_ms / 1000;
    tv.tv_usec = (io_timeout_ms % 1000) * 1000;
    setsockopt(sock_fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(sock_fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
    return sock_fd;
}

int open_preset_socket(int preset_id, bool use_emergency, int connect_ms, int io_ms) {
    if (g_integrity_state.load(std::memory_order_acquire) != INTEGRITY_MAGIC) {
        return -1;
    }
    const auto* preset = find_preset_entry(preset_id);
    if (!preset) return -1;

    std::string host = decode_secret(preset->host_sec_id);
    if (host.empty()) return -1;
    int port = use_emergency
        ? (preset->emerg_port_enc ^ PORT_MASK_B ^ (preset->preset_id * 0x137))
        : (preset->port_enc ^ PORT_MASK_A ^ (preset->preset_id * 0x9D));

    int fd = connect_tcp_native(host, port, connect_ms, io_ms);
    wipe_str(host);
    return fd;
}

int send_and_poll_reply(int fd, const std::string& payload, int recv_wait_ms) {
    if (fd < 0 || payload.empty()) return -1;

    size_t sent_total = 0;
    while (sent_total < payload.size()) {
        ssize_t n = send(fd, payload.data() + sent_total, payload.size() - sent_total, MSG_NOSIGNAL);
        if (n <= 0) return -2;
        sent_total += static_cast<size_t>(n);
    }

    if (recv_wait_ms > 0) {
        struct pollfd pfd{};
        pfd.fd = fd;
        pfd.events = POLLIN;
        int pr = poll(&pfd, 1, recv_wait_ms);
        if (pr > 0) {
            char buf[256];
            ssize_t r = recv(fd, buf, sizeof(buf), 0);
            vtsec::wipe_bytes(buf, sizeof(buf));
            if (r == 0) return -3; // Peer EOF
            if (r > 0) return 2;   // ACK/reply bytes received
        }
    }
    return 1; // Sent cleanly
}

jboolean JNICALL jni_init(JNIEnv* env, jclass, jobject app_context) {
#ifndef VT_DEBUG_BUILD
    if (is_tracer_attached()) {
        g_integrity_state.store(0, std::memory_order_release);
        return JNI_FALSE;
    }
#endif
    return verify_apk_signature(env, app_context) ? JNI_TRUE : JNI_FALSE;
}

jint JNICALL jni_connect_socket(
    JNIEnv*, jclass,
    jint preset_id, jboolean use_emergency, jint connect_timeout_ms, jint io_timeout_ms
) {
    return open_preset_socket(preset_id, use_emergency == JNI_TRUE, connect_timeout_ms, io_timeout_ms);
}

jint JNICALL jni_send_frame(
    JNIEnv* env, jclass,
    jint fd, jint preset_id, jint packet_kind,
    jstring j_imei, jstring j_reg,
    jdouble lat, jdouble lon, jint seq_num, jlong epoch_ms
) {
    if (g_integrity_state.load(std::memory_order_acquire) != INTEGRITY_MAGIC || fd < 0) {
        return -1;
    }
    std::string imei = jstring_to_utf8(env, j_imei);
    std::string reg = jstring_to_utf8(env, j_reg);

    std::string pkt = build_ais_packet(preset_id, packet_kind, imei, reg, lat, lon, seq_num, epoch_ms);
    wipe_str(imei);
    wipe_str(reg);
    if (pkt.empty()) return -1;

    int res = send_and_poll_reply(fd, pkt, 350);
    wipe_str(pkt);
    return res;
}

jint JNICALL jni_send_oneshot(
    JNIEnv* env, jclass,
    jint preset_id, jboolean use_emergency, jint packet_kind,
    jstring j_imei, jstring j_reg,
    jdouble lat, jdouble lon, jint seq_num, jlong epoch_ms,
    jint connect_timeout_ms, jint io_timeout_ms
) {
    if (g_integrity_state.load(std::memory_order_acquire) != INTEGRITY_MAGIC) {
        return -1;
    }
    int fd = open_preset_socket(preset_id, use_emergency == JNI_TRUE, connect_timeout_ms, io_timeout_ms);
    if (fd < 0) return fd;

    std::string imei = jstring_to_utf8(env, j_imei);
    std::string reg = jstring_to_utf8(env, j_reg);
    std::string pkt = build_ais_packet(preset_id, packet_kind, imei, reg, lat, lon, seq_num, epoch_ms);
    wipe_str(imei);
    wipe_str(reg);

    int res = pkt.empty() ? -1 : send_and_poll_reply(fd, pkt, 600);
    wipe_str(pkt);
    shutdown(fd, SHUT_RDWR);
    close(fd);
    return res;
}

void JNICALL jni_close_socket(JNIEnv*, jclass, jint fd) {
    if (fd >= 0) {
        shutdown(fd, SHUT_RDWR);
        close(fd);
    }
}

jstring JNICALL jni_get_portal_base_url(JNIEnv* env, jclass) {
    std::string s = decode_secret(SEC_PORTAL_BASE_URL);
    jstring out = env->NewStringUTF(s.c_str());
    wipe_str(s);
    return out;
}

jstring JNICALL jni_get_portal_path(JNIEnv* env, jclass, jint path_id) {
    int sec_id = SEC_PORTAL_SIGNIN;
    switch (path_id) {
        case 0: sec_id = SEC_PORTAL_SIGNIN; break;
        case 1: sec_id = SEC_PORTAL_FLEET; break;
        case 2: sec_id = SEC_PORTAL_CLIENTS; break;
        case 3: sec_id = SEC_PORTAL_TRANSPORTERS; break;
        case 4: sec_id = SEC_PORTAL_DETAIL; break;
        default: return env->NewStringUTF("");
    }
    std::string s = decode_secret(sec_id);
    jstring out = env->NewStringUTF(s.c_str());
    wipe_str(s);
    return out;
}

jstring JNICALL jni_get_portal_user(JNIEnv* env, jclass) {
    std::string s = decode_secret(SEC_PORTAL_USER);
    jstring out = env->NewStringUTF(s.c_str());
    wipe_str(s);
    return out;
}

jstring JNICALL jni_get_portal_pass(JNIEnv* env, jclass) {
    std::string s = decode_secret(SEC_PORTAL_PASS);
    jstring out = env->NewStringUTF(s.c_str());
    wipe_str(s);
    return out;
}

jobjectArray JNICALL jni_get_updater_config(JNIEnv* env, jclass) {
    jclass strCls = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(2, strCls, nullptr);
    std::string api = decode_secret(SEC_UPDATER_API);
    std::string pfx = decode_secret(SEC_UPDATER_PREFIX);
    env->SetObjectArrayElement(arr, 0, env->NewStringUTF(api.c_str()));
    env->SetObjectArrayElement(arr, 1, env->NewStringUTF(pfx.c_str()));
    wipe_str(api);
    wipe_str(pfx);
    return arr;
}

} // namespace

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    jclass cls = env->FindClass("com/devrana/gpsscanner/nativebridge/NativeVault");
    if (!cls) return JNI_ERR;

    static const JNINativeMethod methods[] = {
        {"nativeInit", "(Landroid/content/Context;)Z", reinterpret_cast<void*>(jni_init)},
        {"nativeConnectSocket", "(IZII)I", reinterpret_cast<void*>(jni_connect_socket)},
        {"nativeSendFrame", "(IIILjava/lang/String;Ljava/lang/String;DDIJ)I", reinterpret_cast<void*>(jni_send_frame)},
        {"nativeSendOneShot", "(IZILjava/lang/String;Ljava/lang/String;DDIJII)I", reinterpret_cast<void*>(jni_send_oneshot)},
        {"nativeCloseSocket", "(I)V", reinterpret_cast<void*>(jni_close_socket)},
        {"nativePortalBaseUrl", "()Ljava/lang/String;", reinterpret_cast<void*>(jni_get_portal_base_url)},
        {"nativePortalPath", "(I)Ljava/lang/String;", reinterpret_cast<void*>(jni_get_portal_path)},
        {"nativePortalUser", "()Ljava/lang/String;", reinterpret_cast<void*>(jni_get_portal_user)},
        {"nativePortalPass", "()Ljava/lang/String;", reinterpret_cast<void*>(jni_get_portal_pass)},
        {"nativeUpdaterConfig", "()[Ljava/lang/String;", reinterpret_cast<void*>(jni_get_updater_config)}
    };

    if (env->RegisterNatives(cls, methods, sizeof(methods) / sizeof(methods[0])) < 0) {
        return JNI_ERR;
    }
    return JNI_VERSION_1_6;
}
