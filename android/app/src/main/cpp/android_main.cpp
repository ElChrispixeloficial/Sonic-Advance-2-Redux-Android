#include <SDL.h>
#include <android/log.h>
#include <jni.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <time.h>
#include <ucontext.h>
#include <unistd.h>

extern "C" int sa2_main(int argc, char **argv);

#define EVENT_CAP 96
#define EVENT_LEN 192

static char gCrashPath[512] = "/data/local/tmp/sa2redux_crashlog.txt";
static char gRawPath[512] = "/data/local/tmp/sa2redux_crash_native_raw.txt";
static char gPendingPath[512] = "/data/local/tmp/sa2redux_crashlog_pending";
static char gStage[256] = "native entry";
static char gLastError[256] = "";
static char gEvents[EVENT_CAP][EVENT_LEN];
static volatile int gEventWrite = 0;
static volatile sig_atomic_t gInCrash = 0;
static unsigned long gHeartbeat = 0;

static void put(int fd, const char *s, size_t n = 0)
{
    if (n == 0)
        n = strlen(s);
    size_t off = 0;
    while (off < n) {
        ssize_t w = write(fd, s + off, n - off);
        if (w > 0)
            off += (size_t)w;
        else if (w < 0 && errno == EINTR)
            continue;
        else
            break;
    }
}

static void put_hex(int fd, uint64_t v)
{
    static const char digits[] = "0123456789abcdef";
    char buf[19];
    buf[0] = '0';
    buf[1] = 'x';
    for (int i = 0; i < 16; i++)
        buf[2 + i] = digits[(v >> (60 - 4 * i)) & 0xf];
    put(fd, buf, 18);
}

static void put_dec(int fd, uint64_t v)
{
    char buf[24];
    int n = 0;
    if (v == 0)
        buf[n++] = '0';
    while (v > 0) {
        buf[n++] = (char)('0' + (v % 10));
        v /= 10;
    }
    while (n > 0)
        put(fd, &buf[--n], 1);
}

static void put_kv_hex(int fd, const char *key, uint64_t v)
{
    put(fd, key);
    put_hex(fd, v);
    put(fd, "\n");
}

static const char *sig_name(int sig)
{
    switch (sig) {
    case SIGSEGV: return "SIGSEGV";
    case SIGABRT: return "SIGABRT";
    case SIGBUS: return "SIGBUS";
    case SIGFPE: return "SIGFPE";
    case SIGILL: return "SIGILL";
    case SIGSYS: return "SIGSYS";
    case SIGTRAP: return "SIGTRAP";
    default: return "SIGNAL";
    }
}

static void ring_push(const char *event)
{
    if (event == nullptr)
        return;
    int slot = __atomic_fetch_add(&gEventWrite, 1, __ATOMIC_RELAXED) % EVENT_CAP;
    size_t len = strlen(event);
    if (len >= EVENT_LEN)
        len = EVENT_LEN - 1;
    for (size_t i = 0; i < len; i++)
        gEvents[slot][i] = event[i];
    gEvents[slot][len] = '\0';
}

static void dump_ring(int fd)
{
    int w = __atomic_load_n(&gEventWrite, __ATOMIC_RELAXED);
    int count = w < EVENT_CAP ? w : EVENT_CAP;
    int start = w - count;
    put(fd, "=== ULTIMOS EVENTOS (buffer circular) ===\n");
    for (int i = 0; i < count; i++) {
        const char *ev = gEvents[(start + i) % EVENT_CAP];
        if (ev[0] == '\0')
            continue;
        put(fd, "  ");
        put_dec(fd, (uint64_t)(start + i));
        put(fd, ": ");
        put(fd, ev);
        put(fd, "\n");
    }
}

static void dump_raw_crash(int fd, int sig, siginfo_t *info, void *uctx)
{
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    put(fd, "\n=== SA2 REDUX CRASHLOG (nativo) ===\n");
    put(fd, "epoch_sec=");
    put_dec(fd, (uint64_t)ts.tv_sec);
    put(fd, "\n");
    put(fd, "pid=");
    put_dec(fd, (uint64_t)getpid());
    put(fd, " tid=");
    put_dec(fd, (uint64_t)gettid());
    put(fd, "\n");
    put(fd, "signal=");
    put_dec(fd, (uint64_t)sig);
    put(fd, " (");
    put(fd, sig_name(sig));
    put(fd, ")\n");
    put_kv_hex(fd, "si_addr=", info ? (uint64_t)(uintptr_t)info->si_addr : 0);
    put(fd, "si_code=");
    put_dec(fd, info ? (uint64_t)info->si_code : 0);
    put(fd, "\n");
    put(fd, "stage=");
    put(fd, gStage);
    put(fd, "\n");
    put(fd, "last_error=");
    put(fd, gLastError);
    put(fd, "\n");
    dump_ring(fd);

    uint64_t pc = 0, sp = 0, fp = 0, lr = 0;
#if defined(__aarch64__)
    const mcontext_t *mc = &((ucontext_t *)uctx)->uc_mcontext;
    for (int i = 0; i < 31; i++) {
        put(fd, "  x");
        put_dec(fd, (uint64_t)i);
        put(fd, "=");
        put_hex(fd, mc->regs[i]);
        put(fd, "\n");
    }
    put_kv_hex(fd, "sp=", mc->sp);
    put_kv_hex(fd, "pc=", mc->pc);
    put_kv_hex(fd, "pstate=", mc->pstate);
    put_kv_hex(fd, "fault_address=", mc->fault_address);
    pc = mc->pc;
    sp = mc->sp;
    fp = mc->regs[29];
    lr = mc->regs[30];
#endif

    put(fd, "=== RAW BACKTRACE (direcciones) ===\n");
    put(fd, "bt=");
    put_hex(fd, pc);
    put(fd, "\n");
    if (fp > sp && fp < sp + 262144 && (fp & 7) == 0) {
        uint64_t cur = fp;
        for (int i = 0; i < 32; i++) {
            if (cur <= sp || cur > sp + 262144 || (cur & 7) != 0)
                break;
            uint64_t pair[2];
            const uint64_t *frameWords = (const uint64_t *)(uintptr_t)cur;
            pair[0] = frameWords[0];
            pair[1] = frameWords[1];
            uint64_t next = pair[0], ret = pair[1];
            if (ret == 0)
                break;
            put(fd, "bt=");
            put_hex(fd, ret);
            put(fd, "\n");
            if (next <= cur || next > sp + 262144)
                break;
            cur = next;
        }
    } else if (lr != 0) {
        put(fd, "bt=");
        put_hex(fd, lr);
        put(fd, "\n");
    }

    put(fd, "stack words from sp:\n");
    if (sp != 0) {
        const uint64_t *words = (const uint64_t *)(uintptr_t)sp;
        for (int i = 0; i < 48; i++) {
            put(fd, "  +");
            put_dec(fd, (uint64_t)(i * 8));
            put(fd, "=");
            put_hex(fd, words[i]);
            put(fd, "\n");
        }
    }
}

static void native_crash_handler(int sig, siginfo_t *info, void *uctx)
{
    if (gInCrash)
        _exit(128 + sig);
    gInCrash = 1;

    int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd < 0)
        fd = open("/data/local/tmp/sa2redux_crashlog.txt", O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd >= 0) {
        dump_raw_crash(fd, sig, info, uctx);
        close(fd);
    }

    int raw = open(gRawPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (raw >= 0) {
        dump_raw_crash(raw, sig, info, uctx);
        close(raw);
    }

    int marker = open(gPendingPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (marker >= 0) {
        put(marker, "native\n");
        close(marker);
    }

    struct sigaction dfl;
    memset(&dfl, 0, sizeof(dfl));
    dfl.sa_handler = SIG_DFL;
    sigemptyset(&dfl.sa_mask);
    sigaction(sig, &dfl, nullptr);
    raise(sig);
    _exit(128 + sig);
}

static void install_crash_handlers()
{
    static char altstack[65536];
    stack_t ss;
    memset(&ss, 0, sizeof(ss));
    ss.ss_sp = altstack;
    ss.ss_size = sizeof(altstack);
    sigaltstack(&ss, nullptr);

    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = native_crash_handler;
    sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
    sigemptyset(&sa.sa_mask);
    const int sigs[] = { SIGSEGV, SIGABRT, SIGBUS, SIGFPE, SIGILL, SIGSYS };
    for (int sig : sigs)
        sigaction(sig, &sa, nullptr);
}

static void set_crash_dir(const char *dir)
{
    if (dir == nullptr || *dir == '\0')
        return;
    snprintf(gCrashPath, sizeof(gCrashPath), "%s/crashlog.txt", dir);
    snprintf(gRawPath, sizeof(gRawPath), "%s/crash_native_raw.txt", dir);
    snprintf(gPendingPath, sizeof(gPendingPath), "%s/crashlog_pending", dir);
}

extern "C" JNIEXPORT void JNICALL
Java_com_chrispixel_sa2redux_MainActivity_nativeSetCrashDir(JNIEnv *env, jclass, jstring internalDir)
{
    if (internalDir == nullptr)
        return;
    const char *dir = env->GetStringUTFChars(internalDir, nullptr);
    if (dir != nullptr) {
        set_crash_dir(dir);
        env->ReleaseStringUTFChars(internalDir, dir);
    }
    install_crash_handlers();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_chrispixel_sa2redux_MainActivity_nativeSymbolicateRaw(JNIEnv *env, jclass, jstring rawPath)
{
    if (rawPath == nullptr)
        return env->NewStringUTF("");
    const char *path = env->GetStringUTFChars(rawPath, nullptr);
    if (path == nullptr)
        return env->NewStringUTF("");
    FILE *f = fopen(path, "r");
    env->ReleaseStringUTFChars(rawPath, path);
    if (f == nullptr)
        return env->NewStringUTF("(no hay volcado nativo pendiente)\n");

    static char out[24576];
    out[0] = '\0';
    char line[512];
    int count = 0;
    while (fgets(line, sizeof(line), f) != nullptr) {
        if (strncmp(line, "bt=0x", 5) != 0)
            continue;
        uint64_t addr = 0;
        const char *p = line + 5;
        while (*p) {
            char c = *p++;
            int v;
            if (c >= '0' && c <= '9') v = c - '0';
            else if (c >= 'a' && c <= 'f') v = c - 'a' + 10;
            else if (c >= 'A' && c <= 'F') v = c - 'A' + 10;
            else break;
            addr = (addr << 4) | (uint64_t)v;
        }
        Dl_info info;
        char entry[768];
        if (dladdr((void *)(uintptr_t)addr, &info) != 0 && info.dli_fname != nullptr) {
            const char *base = strrchr(info.dli_fname, '/');
            base = base ? base + 1 : info.dli_fname;
            const char *sym = info.dli_sname ? info.dli_sname : "??";
            unsigned long off = info.dli_saddr
                ? (unsigned long)((char *)(uintptr_t)addr - (char *)info.dli_saddr) : 0;
            snprintf(entry, sizeof(entry), "  #%02d %s!%s+0x%lx [0x%llx]\n",
                     count++, base, sym, off, (unsigned long long)addr);
        } else {
            snprintf(entry, sizeof(entry), "  #%02d 0x%llx (sin simbolos)\n",
                     count++, (unsigned long long)addr);
        }
        if (strlen(out) + strlen(entry) < sizeof(out) - 1)
            strcat(out, entry);
    }
    fclose(f);
    if (count == 0)
        return env->NewStringUTF("(sin direcciones de backtrace)\n");
    return env->NewStringUTF(out);
}

extern "C" void Android_TraceStage(const char *stage)
{
    if (stage == nullptr)
        return;
    snprintf(gStage, sizeof(gStage), "%s", stage);
    ring_push(stage);
    int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd >= 0) {
        struct timespec ts;
        clock_gettime(CLOCK_REALTIME, &ts);
        put(fd, "[");
        put_dec(fd, (uint64_t)ts.tv_sec);
        put(fd, "] stage=");
        put(fd, stage);
        put(fd, "\n");
        close(fd);
    }
    __android_log_print(ANDROID_LOG_INFO, "SA2Redux", "stage=%s", stage);
}

extern "C" void Android_TraceError(const char *stage, const char *msg)
{
    if (stage != nullptr)
        snprintf(gStage, sizeof(gStage), "%s", stage);
    if (msg != nullptr)
        snprintf(gLastError, sizeof(gLastError), "%s", msg);
    char entry[EVENT_LEN];
    snprintf(entry, sizeof(entry), "ERROR %s: %s", stage ? stage : "unknown", msg ? msg : "");
    ring_push(entry);
    int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd >= 0) {
        struct timespec ts;
        clock_gettime(CLOCK_REALTIME, &ts);
        put(fd, "[");
        put_dec(fd, (uint64_t)ts.tv_sec);
        put(fd, "] ERROR stage=");
        put(fd, stage ? stage : "unknown");
        put(fd, " msg=");
        put(fd, msg ? msg : "");
        put(fd, "\n");
        close(fd);
    }
    __android_log_print(ANDROID_LOG_ERROR, "SA2Redux", "%s: %s", stage ? stage : "unknown", msg ? msg : "");
}

extern "C" void Android_Heartbeat(void)
{
    unsigned long n = __atomic_add_fetch(&gHeartbeat, 1, __ATOMIC_RELAXED);
    if ((n % 120) == 0) {
        char entry[EVENT_LEN];
        snprintf(entry, sizeof(entry), "latido: %lu frames", n);
        ring_push(entry);
    }
}

int main(int argc, char **argv)
{
    install_crash_handlers();
    Android_TraceStage("main: entrada nativa");

    const char *dir = SDL_AndroidGetInternalStoragePath();
    if (dir != nullptr) {
        set_crash_dir(dir);
        if (mkdir(dir, 0700) != 0 && errno != EEXIST)
            Android_TraceError("main: mkdir", strerror(errno));
        if (chdir(dir) != 0)
            Android_TraceError("main: chdir", strerror(errno));
        else
            Android_TraceStage("main: cwd = almacenamiento interno");
    } else {
        Android_TraceError("main: almacenamiento interno", SDL_GetError());
        if (chdir("/data/local/tmp") != 0)
            Android_TraceError("main: chdir fallback", strerror(errno));
    }

    SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight");
    Android_TraceStage("main: llamando a sa2_main");
    int result = sa2_main(argc, argv);
    Android_TraceStage("main: sa2_main terminó");
    return result;
}
