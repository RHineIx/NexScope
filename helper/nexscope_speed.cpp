// NexScope ARM64 in-process time-scale library (libnexscope_speed.so).
// Injected into the target process by nexscope-helper.
// Installs atomic ELF PLT/GOT hooks on time and sleep functions across loaded
// game/app modules and reads live multiplier updates from a shared mmap file.

#include <atomic>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <link.h>
#include <mutex>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <unistd.h>

namespace {

constexpr uint64_t kCtlMagic = 0x4E58545353484D31ULL; // "NXTSSHM1"
constexpr uint32_t kCtlVersion = 1;
constexpr double kMinScale = 0.1;
constexpr double kMaxScale = 10.0;
constexpr int kMaxClockId = 16;

struct alignas(8) TimeScaleCtl {
    uint64_t magic;
    uint32_t version;
    std::atomic<uint32_t> hooks;
    std::atomic<uint64_t> seq;
    std::atomic<double> scale;
    uint64_t reserved[4];
};

static_assert(sizeof(TimeScaleCtl) == 64, "TimeScaleCtl must be 64 bytes");

struct ClockState {
    bool init = false;
    int64_t realBaseNs = 0;
    int64_t virtBaseNs = 0;
    int64_t lastVirtNs = 0;
};

static TimeScaleCtl* g_ctl = nullptr;
static std::mutex g_timeMu;
static uint64_t g_lastSeq = 0;
static double g_scale = 1.0;
static ClockState g_clocks[kMaxClockId];
static ClockState g_gtodState;

using FnClockGettime = int (*)(clockid_t, struct timespec*);
using FnGettimeofday = int (*)(struct timeval*, struct timezone*);
using FnTime = time_t (*)(time_t*);
using FnNanosleep = int (*)(const struct timespec*, struct timespec*);
using FnUsleep = int (*)(useconds_t);
using FnClockNanosleep = int (*)(clockid_t, int, const struct timespec*, struct timespec*);

static FnClockGettime g_realClockGettime = nullptr;
static FnGettimeofday g_realGettimeofday = nullptr;
static FnTime g_realTime = nullptr;
static FnNanosleep g_realNanosleep = nullptr;
static FnUsleep g_realUsleep = nullptr;
static FnClockNanosleep g_realClockNanosleep = nullptr;

static inline int64_t tsToNs(const struct timespec& ts) {
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + static_cast<int64_t>(ts.tv_nsec);
}

static inline void nsToTs(int64_t ns, struct timespec* ts) {
    if (ns < 0) ns = 0;
    ts->tv_sec = static_cast<time_t>(ns / 1000000000LL);
    ts->tv_nsec = static_cast<long>(ns % 1000000000LL);
}

static inline int64_t tvToUs(const struct timeval& tv) {
    return static_cast<int64_t>(tv.tv_sec) * 1000000LL + static_cast<int64_t>(tv.tv_usec);
}

static inline void usToTv(int64_t us, struct timeval* tv) {
    if (us < 0) us = 0;
    tv->tv_sec = static_cast<time_t>(us / 1000000LL);
    tv->tv_usec = static_cast<suseconds_t>(us % 1000000LL);
}

static inline double sanitizeScale(double s) {
    if (!std::isfinite(s)) return 1.0;
    if (s < kMinScale) return kMinScale;
    if (s > kMaxScale) return kMaxScale;
    return s;
}

static bool isScalableClock(clockid_t clk) {
    switch (clk) {
        case CLOCK_REALTIME:
        case CLOCK_MONOTONIC:
        case CLOCK_MONOTONIC_RAW:
        case CLOCK_REALTIME_COARSE:
        case CLOCK_MONOTONIC_COARSE:
        case CLOCK_BOOTTIME:
            return true;
        default:
            return false;
    }
}

static bool isMonotonicClock(clockid_t clk) {
    return clk == CLOCK_MONOTONIC || clk == CLOCK_MONOTONIC_RAW ||
           clk == CLOCK_MONOTONIC_COARSE || clk == CLOCK_BOOTTIME;
}

// Rebase all initialized clocks seamlessly whenever the helper updates seq/scale.
// Caller must hold g_timeMu.
static void syncScaleLocked() {
    if (!g_ctl || g_ctl->magic != kCtlMagic) return;
    uint64_t seq = g_ctl->seq.load(std::memory_order_acquire);
    if (seq == g_lastSeq) return;

    double nextScale = sanitizeScale(g_ctl->scale.load(std::memory_order_relaxed));
    double oldScale = g_scale;

    if (g_realClockGettime) {
        for (int i = 0; i < kMaxClockId; ++i) {
            if (!g_clocks[i].init) continue;
            struct timespec realTs{};
            if (g_realClockGettime(static_cast<clockid_t>(i), &realTs) == 0) {
                int64_t realNs = tsToNs(realTs);
                int64_t delta = realNs - g_clocks[i].realBaseNs;
                int64_t virtNow = g_clocks[i].virtBaseNs +
                    static_cast<int64_t>(static_cast<double>(delta) * oldScale);
                if (isMonotonicClock(static_cast<clockid_t>(i)) && virtNow < g_clocks[i].lastVirtNs) {
                    virtNow = g_clocks[i].lastVirtNs;
                }
                g_clocks[i].realBaseNs = realNs;
                g_clocks[i].virtBaseNs = virtNow;
                g_clocks[i].lastVirtNs = virtNow;
            }
        }
    }
    if (g_gtodState.init && g_realGettimeofday) {
        struct timeval realTv{};
        if (g_realGettimeofday(&realTv, nullptr) == 0) {
            int64_t realUs = tvToUs(realTv);
            int64_t delta = realUs - g_gtodState.realBaseNs;
            int64_t virtNow = g_gtodState.virtBaseNs +
                static_cast<int64_t>(static_cast<double>(delta) * oldScale);
            g_gtodState.realBaseNs = realUs;
            g_gtodState.virtBaseNs = virtNow;
            g_gtodState.lastVirtNs = virtNow;
        }
    }

    g_scale = nextScale;
    g_lastSeq = seq;
}

static double currentScaleFast() {
    if (!g_ctl || g_ctl->magic != kCtlMagic) return 1.0;
    return sanitizeScale(g_ctl->scale.load(std::memory_order_relaxed));
}

// ---------- Hooked time & sleep functions ----------

static int hooked_clock_gettime(clockid_t clk_id, struct timespec* tp) {
    FnClockGettime realFn = g_realClockGettime ? g_realClockGettime : &::clock_gettime;
    int rc = realFn(clk_id, tp);
    if (rc != 0 || !tp || !isScalableClock(clk_id)) return rc;
    int idx = static_cast<int>(clk_id);
    if (idx < 0 || idx >= kMaxClockId) return rc;

    int64_t realNs = tsToNs(*tp);
    int64_t virtNs = realNs;
    {
        std::lock_guard<std::mutex> lk(g_timeMu);
        syncScaleLocked();
        ClockState& st = g_clocks[idx];
        if (!st.init) {
            st.init = true;
            st.realBaseNs = realNs;
            st.virtBaseNs = realNs;
            st.lastVirtNs = realNs;
            virtNs = realNs;
        } else {
            int64_t delta = realNs - st.realBaseNs;
            virtNs = st.virtBaseNs + static_cast<int64_t>(static_cast<double>(delta) * g_scale);
            if (isMonotonicClock(clk_id) && virtNs < st.lastVirtNs) {
                virtNs = st.lastVirtNs;
            }
            st.lastVirtNs = virtNs;
        }
    }
    nsToTs(virtNs, tp);
    return 0;
}

static int hooked_gettimeofday(struct timeval* tv, struct timezone* tz) {
    FnGettimeofday realFn = g_realGettimeofday ? g_realGettimeofday : &::gettimeofday;
    int rc = realFn(tv, tz);
    if (rc != 0 || !tv) return rc;

    int64_t realUs = tvToUs(*tv);
    int64_t virtUs = realUs;
    {
        std::lock_guard<std::mutex> lk(g_timeMu);
        syncScaleLocked();
        if (!g_gtodState.init) {
            g_gtodState.init = true;
            g_gtodState.realBaseNs = realUs;
            g_gtodState.virtBaseNs = realUs;
            g_gtodState.lastVirtNs = realUs;
            virtUs = realUs;
        } else {
            int64_t delta = realUs - g_gtodState.realBaseNs;
            virtUs = g_gtodState.virtBaseNs +
                static_cast<int64_t>(static_cast<double>(delta) * g_scale);
            g_gtodState.lastVirtNs = virtUs;
        }
    }
    usToTv(virtUs, tv);
    return 0;
}

static time_t hooked_time(time_t* tloc) {
    struct timeval tv{};
    if (hooked_gettimeofday(&tv, nullptr) == 0) {
        if (tloc) *tloc = tv.tv_sec;
        return tv.tv_sec;
    }
    FnTime realFn = g_realTime ? g_realTime : &::time;
    return realFn(tloc);
}

static int hooked_nanosleep(const struct timespec* req, struct timespec* rem) {
    FnNanosleep realFn = g_realNanosleep ? g_realNanosleep : &::nanosleep;
    if (!req || req->tv_sec < 0 || req->tv_nsec < 0 || req->tv_nsec >= 1000000000L) {
        return realFn(req, rem);
    }
    double s = currentScaleFast();
    if (std::fabs(s - 1.0) < 0.001) return realFn(req, rem);
    int64_t reqNs = tsToNs(*req);
    int64_t scaledNs = static_cast<int64_t>(static_cast<double>(reqNs) / s);
    if (reqNs > 0 && scaledNs < 1000LL) scaledNs = 1000LL;
    struct timespec adj{};
    nsToTs(scaledNs, &adj);
    return realFn(&adj, rem);
}

static int hooked_usleep(useconds_t usec) {
    FnUsleep realFn = g_realUsleep ? g_realUsleep : &::usleep;
    double s = currentScaleFast();
    if (std::fabs(s - 1.0) < 0.001 || usec == 0) return realFn(usec);
    double scaled = static_cast<double>(usec) / s;
    if (scaled < 1.0) scaled = 1.0;
    if (scaled > 1e7) scaled = 1e7;
    return realFn(static_cast<useconds_t>(scaled));
}

static int hooked_clock_nanosleep(
    clockid_t clk_id, int flags, const struct timespec* req, struct timespec* rem) {
    FnClockNanosleep realFn = g_realClockNanosleep ? g_realClockNanosleep : &::clock_nanosleep;
    if (!req || (flags & TIMER_ABSTIME) != 0) {
        return realFn(clk_id, flags, req, rem);
    }
    double s = currentScaleFast();
    if (std::fabs(s - 1.0) < 0.001) return realFn(clk_id, flags, req, rem);
    int64_t reqNs = tsToNs(*req);
    int64_t scaledNs = static_cast<int64_t>(static_cast<double>(reqNs) / s);
    if (reqNs > 0 && scaledNs < 1000LL) scaledNs = 1000LL;
    struct timespec adj{};
    nsToTs(scaledNs, &adj);
    return realFn(clk_id, flags, &adj, rem);
}

// ---------- ELF PLT/GOT hook installer ----------

struct HookTarget {
    const char* name;
    void* replacement;
};

static const HookTarget kTargets[] = {
    {"clock_gettime", reinterpret_cast<void*>(&hooked_clock_gettime)},
    {"gettimeofday", reinterpret_cast<void*>(&hooked_gettimeofday)},
    {"time", reinterpret_cast<void*>(&hooked_time)},
    {"nanosleep", reinterpret_cast<void*>(&hooked_nanosleep)},
    {"usleep", reinterpret_cast<void*>(&hooked_usleep)},
    {"clock_nanosleep", reinterpret_cast<void*>(&hooked_clock_nanosleep)},
};

static bool shouldSkipModule(const char* name) {
    if (!name || !name[0]) return false;
    if (strstr(name, "libnexscope_speed.so")) return true;
    if (strstr(name, "/libc.so")) return true;
    if (strstr(name, "/libdl.so")) return true;
    if (strstr(name, "/linker64")) return true;
    if (strstr(name, "[vdso]")) return true;
    // Skip system IPC/logging/crypto/GPU driver libs so 10x speed never
    // triggers Binder timeouts or GPU fence watchdog resets.
    if (strstr(name, "/libbinder")) return true;
    if (strstr(name, "/liblog.so")) return true;
    if (strstr(name, "/libssl.so") || strstr(name, "/libcrypto.so")) return true;
    if (strstr(name, "/libsqlite.so")) return true;
    if (strstr(name, "/libvulkan.so") || strstr(name, "/libEGL") || strstr(name, "/libGLES")) return true;
    return false;
}

static bool patchGotSlot(void** slot, void* replacement) {
    uintptr_t addr = reinterpret_cast<uintptr_t>(slot);
    long pageSize = sysconf(_SC_PAGESIZE);
    if (pageSize <= 0) pageSize = 4096;
    uintptr_t pageStart = addr & ~(static_cast<uintptr_t>(pageSize) - 1);

    if (mprotect(reinterpret_cast<void*>(pageStart), static_cast<size_t>(pageSize),
                 PROT_READ | PROT_WRITE) != 0) {
        return false;
    }
    __atomic_store_n(slot, replacement, __ATOMIC_RELEASE);
    return true;
}

static uint32_t patchRelocations(
    Elf64_Addr loadBias,
    const Elf64_Rela* relas,
    size_t relaBytes,
    const Elf64_Sym* symtab,
    const char* strtab) {
    if (!relas || !symtab || !strtab || relaBytes == 0) return 0;
    uint32_t patched = 0;
    size_t count = relaBytes / sizeof(Elf64_Rela);
    for (size_t i = 0; i < count; ++i) {
        uint32_t rtype = ELF64_R_TYPE(relas[i].r_info);
        if (rtype != R_AARCH64_JUMP_SLOT && rtype != R_AARCH64_GLOB_DAT) continue;
        uint32_t symIdx = ELF64_R_SYM(relas[i].r_info);
        const char* symName = strtab + symtab[symIdx].st_name;
        if (!symName || !symName[0]) continue;
        for (const auto& t : kTargets) {
            if (strcmp(symName, t.name) == 0) {
                void** slot = reinterpret_cast<void**>(loadBias + relas[i].r_offset);
                if (patchGotSlot(slot, t.replacement)) {
                    patched++;
                }
                break;
            }
        }
    }
    return patched;
}

static int phdrCallback(struct dl_phdr_info* info, size_t /*size*/, void* data) {
    if (!info || !info->dlpi_phdr || shouldSkipModule(info->dlpi_name)) return 0;
    auto* totalHooks = static_cast<uint32_t*>(data);

    const Elf64_Dyn* dyn = nullptr;
    for (Elf64_Half i = 0; i < info->dlpi_phnum; ++i) {
        if (info->dlpi_phdr[i].p_type == PT_DYNAMIC) {
            dyn = reinterpret_cast<const Elf64_Dyn*>(info->dlpi_addr + info->dlpi_phdr[i].p_vaddr);
            break;
        }
    }
    if (!dyn) return 0;

    const Elf64_Sym* symtab = nullptr;
    const char* strtab = nullptr;
    const Elf64_Rela* jmprel = nullptr;
    size_t jmprelSize = 0;
    const Elf64_Rela* rela = nullptr;
    size_t relaSize = 0;

    auto dynPtr = [&](Elf64_Addr raw) -> uintptr_t {
        if (raw == 0) return 0;
        return (raw < info->dlpi_addr) ? (info->dlpi_addr + raw) : raw;
    };

    for (const Elf64_Dyn* d = dyn; d->d_tag != DT_NULL; ++d) {
        switch (d->d_tag) {
            case DT_SYMTAB:
                symtab = reinterpret_cast<const Elf64_Sym*>(dynPtr(d->d_un.d_ptr));
                break;
            case DT_STRTAB:
                strtab = reinterpret_cast<const char*>(dynPtr(d->d_un.d_ptr));
                break;
            case DT_JMPREL:
                jmprel = reinterpret_cast<const Elf64_Rela*>(dynPtr(d->d_un.d_ptr));
                break;
            case DT_PLTRELSZ:
                jmprelSize = static_cast<size_t>(d->d_un.d_val);
                break;
            case DT_RELA:
                rela = reinterpret_cast<const Elf64_Rela*>(dynPtr(d->d_un.d_ptr));
                break;
            case DT_RELASZ:
                relaSize = static_cast<size_t>(d->d_un.d_val);
                break;
            default:
                break;
        }
    }

    if (!symtab || !strtab) return 0;
    *totalHooks += patchRelocations(info->dlpi_addr, jmprel, jmprelSize, symtab, strtab);
    *totalHooks += patchRelocations(info->dlpi_addr, rela, relaSize, symtab, strtab);
    return 0;
}

static void mapControlBlock() {
    char path[128];
    snprintf(path, sizeof(path), "/data/local/tmp/nexscope_ts_%d.ctl", static_cast<int>(getpid()));
    int fd = open(path, O_RDWR);
    if (fd < 0) return;
    void* mem = mmap(nullptr, sizeof(TimeScaleCtl), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (mem == MAP_FAILED) return;
    auto* ctl = static_cast<TimeScaleCtl*>(mem);
    if (ctl->magic != kCtlMagic || ctl->version != kCtlVersion) {
        munmap(mem, sizeof(TimeScaleCtl));
        return;
    }
    g_ctl = ctl;
    g_scale = sanitizeScale(g_ctl->scale.load(std::memory_order_relaxed));
    g_lastSeq = g_ctl->seq.load(std::memory_order_acquire);
}

static void resolveRealSymbols() {
    void* libc = dlopen("libc.so", RTLD_NOW | RTLD_NOLOAD);
    if (!libc) libc = RTLD_DEFAULT;
    g_realClockGettime = reinterpret_cast<FnClockGettime>(dlsym(libc, "clock_gettime"));
    g_realGettimeofday = reinterpret_cast<FnGettimeofday>(dlsym(libc, "gettimeofday"));
    g_realTime = reinterpret_cast<FnTime>(dlsym(libc, "time"));
    g_realNanosleep = reinterpret_cast<FnNanosleep>(dlsym(libc, "nanosleep"));
    g_realUsleep = reinterpret_cast<FnUsleep>(dlsym(libc, "usleep"));
    g_realClockNanosleep = reinterpret_cast<FnClockNanosleep>(dlsym(libc, "clock_nanosleep"));
}

__attribute__((constructor))
static void nexscope_speed_init() {
    resolveRealSymbols();
    mapControlBlock();
    uint32_t hooks = 0;
    dl_iterate_phdr(phdrCallback, &hooks);
    if (g_ctl) {
        g_ctl->hooks.store(hooks, std::memory_order_release);
    }
}

} // namespace
