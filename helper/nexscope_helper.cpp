// NexScope root helper — original implementation.
// Line protocol on stdin/stdout. Every response ends with a line "END".
// First response line is "OK ..." or "ERR ...".
#include <algorithm>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <condition_variable>
#include <queue>
#include <utility>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <csignal>
#include <fcntl.h>
#include <map>
#include <mutex>
#include <string>
#include <dlfcn.h>
#include <elf.h>
#include <linux/ptrace.h>
#include <sys/mman.h>
#include <sys/ptrace.h>
#include <sys/stat.h>
#include <sys/uio.h>
#include <sys/utsname.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <vector>

static const size_t kMaxResults = 4000000;
static const size_t kChunk = 4u << 20;

enum Type { T_I8, T_I16, T_I32, T_I64, T_F32, T_F64, T_BYTES };
static int typeSize(Type t) {
    switch (t) { case T_I8: return 1; case T_I16: return 2; case T_I32: case T_F32: return 4;
                 case T_I64: case T_F64: return 8; default: return 1; }
}
static bool parseType(const std::string& s, Type& t) {
    if (s=="i8") t=T_I8; else if (s=="i16") t=T_I16; else if (s=="i32") t=T_I32;
    else if (s=="i64") t=T_I64; else if (s=="f32") t=T_F32; else if (s=="f64") t=T_F64;
    else return false;
    return true;
}
static uint64_t parseRaw(Type t, const std::string& s, bool& ok) {
    ok = true; char* end=nullptr;
    if (t==T_F32) { float f=strtof(s.c_str(),&end); uint32_t u; memcpy(&u,&f,4); if(end==s.c_str()) ok=false; return u; }
    if (t==T_F64) { double d=strtod(s.c_str(),&end); uint64_t u; memcpy(&u,&d,8); if(end==s.c_str()) ok=false; return u; }
    long long v = strtoll(s.c_str(), &end, 0);
    if (end==s.c_str()) ok=false;
    uint64_t mask = typeSize(t)==8 ? ~0ULL : ((1ULL<<(typeSize(t)*8))-1);
    return ((uint64_t)v) & mask;
}
static double rawAsDouble(Type t, uint64_t raw) {
    switch (t) {
        case T_I8: return (int8_t)raw; case T_I16: return (int16_t)raw;
        case T_I32: return (int32_t)raw; case T_I64: return (double)(int64_t)raw;
        case T_F32: { uint32_t u=(uint32_t)raw; float f; memcpy(&f,&u,4); return f; }
        case T_F64: { double d; memcpy(&d,&raw,8); return d; }
        default: return (double)raw;
    }
}
static std::string formatRaw(Type t, uint64_t raw) {
    char buf[64];
    switch (t) {
        case T_I8: snprintf(buf,sizeof buf,"%d",(int)(int8_t)raw); break;
        case T_I16: snprintf(buf,sizeof buf,"%d",(int)(int16_t)raw); break;
        case T_I32: snprintf(buf,sizeof buf,"%d",(int)(int32_t)raw); break;
        case T_I64: snprintf(buf,sizeof buf,"%lld",(long long)(int64_t)raw); break;
        case T_F32: case T_F64: snprintf(buf,sizeof buf,"%.9g",rawAsDouble(t,raw)); break;
        default: snprintf(buf,sizeof buf,"0x%llx",(unsigned long long)raw); break;
    }
    return buf;
}
static uint64_t loadRaw(const uint8_t* p, Type t) {
    uint64_t v=0; memcpy(&v,p,typeSize(t)); return v;
}
static const char* typeName(Type t) {
    switch (t) { case T_I8: return "i8"; case T_I16: return "i16";
                 case T_I32: return "i32"; case T_I64: return "i64";
                 case T_F32: return "f32"; case T_F64: return "f64";
                 default: return "bytes"; }
}
// Cancel plumbing: the stdin reader thread counts cancellable commands
// (scan/aob/text/refine/pointer) as it queues them; a fire-and-forget
// "cancel" line records the latest such sequence number. The main thread
// numbers the same commands as it starts them, so a cancel that arrives
// before the scan even starts still cancels exactly that scan, and a
// stale cancel never kills the next one.
static std::atomic<long> g_scanSeq{0}, g_cancelSeq{0};
static long g_activeSeq = 0;
static bool cancelled() {
    return g_activeSeq>0 && g_cancelSeq.load()>=g_activeSeq;
}

// ---------- memory IO ----------
static int g_pid = -1;
static long long g_pidStart = 0;  // /proc/<pid>/stat starttime at attach
static int g_memFd = -1;
static void closeMem() { if (g_memFd>=0) { close(g_memFd); g_memFd=-1; } }
// Process start time (stat field 22). Distinguishes the attached process
// from a later process that recycled its pid.
static long long procStartTime(int pid) {
    char path[64]; snprintf(path,sizeof path,"/proc/%d/stat",pid);
    FILE* f=fopen(path,"r"); if(!f) return 0;
    char buf[1024]={0}; size_t n=fread(buf,1,sizeof buf-1,f); fclose(f);
    if (!n) return 0;
    const char* p=strrchr(buf,')'); if(!p) return 0;
    // Fields after comm start at field 3 (state); starttime is field 22,
    // i.e. the 20th token after the closing paren.
    p++;
    for (int i=0;i<19;i++) { while(*p==' ') p++; while(*p && *p!=' ') p++; }
    return strtoll(p,nullptr,10);
}
static bool targetAlive() {
    return g_pid>0 && g_pidStart!=0 && procStartTime(g_pid)==g_pidStart;
}
static bool readMem(int pid, uint64_t addr, void* buf, size_t len) {
    uint8_t* dst=(uint8_t*)buf; size_t done=0;
    while (done<len) {
        struct iovec local{dst+done,len-done};
        struct iovec remote{(void*)(uintptr_t)(addr+done),len-done};
        ssize_t n = process_vm_readv(pid,&local,1,&remote,1,0);
        if (n<=0) break;
        done+=(size_t)n;
    }
    if (done==len) return true;
    int fd=-1; bool ownFd=false;
    if (pid==g_pid) {
        if (g_memFd<0) { char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid); g_memFd=open(path,O_RDWR); }
        fd=g_memFd;
    } else {
        char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid);
        fd=open(path,O_RDONLY); ownFd=fd>=0;
    }
    bool ok=false;
    if (fd>=0) {
        done=0;
        while (done<len) {
            ssize_t n=pread(fd,dst+done,len-done,(off_t)(addr+done));
            if (n<=0) break;
            done+=(size_t)n;
        }
        ok = done==len;
    }
    if (ownFd) close(fd);
    return ok;
}
static bool writeMem(int pid, uint64_t addr, const void* buf, size_t len) {
    const uint8_t* src=(const uint8_t*)buf; size_t done=0;
    while (done<len) {
        struct iovec local{(void*)(src+done),len-done};
        struct iovec remote{(void*)(uintptr_t)(addr+done),len-done};
        ssize_t n = process_vm_writev(pid,&local,1,&remote,1,0);
        if (n<=0) break;
        done+=(size_t)n;
    }
    if (done==len) return true;
    if (pid==g_pid) {
        if (g_memFd<0) { char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid); g_memFd=open(path,O_RDWR); }
        if (g_memFd>=0) {
            done=0;
            while (done<len) {
                ssize_t n=pwrite(g_memFd,src+done,len-done,(off_t)(addr+done));
                if (n<=0) break;
                done+=(size_t)n;
            }
            return done==len;
        }
    }
    return false;
}

// ---------- maps / regions ----------
struct Region { uint64_t start,end,offset; char perms[5]; std::string path; };
static std::vector<Region> readMaps(int pid) {
    std::vector<Region> out;
    char path[64]; snprintf(path,sizeof path,"/proc/%d/maps",pid);
    FILE* f=fopen(path,"r"); if(!f) return out;
    char line[1024];
    while (fgets(line,sizeof line,f)) {
        Region r; unsigned long long s,e,off; char perms[8]={0}; char pth[768]={0};
        int n=sscanf(line,"%llx-%llx %7s %llx %*s %*s %767[^\n]",&s,&e,perms,&off,pth);
        if (n<3) continue;
        r.start=s; r.end=e; r.offset=off; memcpy(r.perms,perms,4); r.perms[4]=0;
        if (n>=5) { const char* p=pth; while(*p==' ') p++; r.path=p; }
        out.push_back(r);
    }
    fclose(f); return out;
}
static bool regionMatch(const Region& r, const std::string& cat, bool needWrite) {
    if (r.perms[0]!='r') return false;
    if (needWrite && r.perms[1]!='w') return false;
    bool anon = r.path.empty() || r.path.rfind("[anon",0)==0;
    // "game": where game values actually live — anonymous GC/malloc arenas,
    // the Java heap, writable data segments of .so files and the executable
    // (IL2CPP static fields in libil2cpp.so .data/.bss), ashmem/memfd.
    // File-backed writable segments are small, so include them all; exclude
    // only stack and device nodes (GPU/binder), which hold no game values.
    if (cat=="game") {
        if (r.perms[1]!='w') return false;
        if (r.path.rfind("[stack",0)==0) return false;
        if (r.path.rfind("/dev/",0)==0 &&
            r.path.rfind("/dev/ashmem",0)!=0) return false;
        return true;
    }
    if (cat=="native") {
        if (r.perms[1]!='w') return false;
        if (r.path.rfind("[stack",0)==0) return false;
        if (r.path.rfind("/dev/",0)==0 &&
            r.path.rfind("/dev/ashmem",0)!=0) return false;
        if (r.path.find("dalvik")!=std::string::npos) return false;
        if (r.path.find("art-")!=std::string::npos) return false;
        if (r.path.find(".dex")!=std::string::npos || r.path.find(".odex")!=std::string::npos ||
            r.path.find(".vdex")!=std::string::npos) return false;
        return true;
    }
    if (cat=="all") return r.perms[1]=='w';
    if (cat=="anon") return anon;
    if (cat=="heap") return anon || r.path=="[heap]";
    if (cat=="libs") return r.path.find(".so")!=std::string::npos;
    if (cat=="stack") return r.path.rfind("[stack",0)==0;
    if (cat=="code") return r.perms[2]=='x';
    return false;
}
static const Region* regionFor(uint64_t addr, const std::vector<Region>& maps) {
    // maps are sorted by start; binary search instead of a linear scan
    // (results formatting calls this once per displayed row).
    size_t lo=0, hi=maps.size();
    while (lo<hi) {
        size_t mid=(lo+hi)/2;
        if (addr<maps[mid].start) hi=mid;
        else if (addr>=maps[mid].end) lo=mid+1;
        else return &maps[mid];
    }
    return nullptr;
}
static std::string regionNameFor(uint64_t addr, const std::vector<Region>& maps) {
    const Region* r=regionFor(addr,maps);
    if (!r) return "?";
    return r->path.empty() ? std::string("[anon]") : r->path;
}
// Stable reference for a file-backed address: "<path>+0x<file offset>".
// Survives ASLR / game restart (same library build), unlike a raw address.
static std::string moduleRefFor(uint64_t addr, const std::vector<Region>& maps) {
    const Region* r=regionFor(addr,maps);
    if (!r || r->path.empty() || r->path[0]!='/') return "";
    uint64_t fileOff = addr - (r->start - r->offset);
    char buf[32]; snprintf(buf,sizeof buf,"+0x%llx",(unsigned long long)fileOff);
    return r->path + buf;
}
static bool resolveModuleRef(const std::string& path, uint64_t fileOff, uint64_t& addr) {
    for (auto& r : readMaps(g_pid)) {
        if (r.path!=path) continue;
        if (fileOff>=r.offset && fileOff<r.offset+(r.end-r.start)) {
            addr = r.start + (fileOff - r.offset);
            return true;
        }
    }
    return false;
}

// ---------- state ----------
struct Hit { uint64_t addr; uint64_t raw; uint64_t aux = 0; };
static std::vector<Hit> g_hits;
static Type g_type = T_I32;
static int g_bytesLen = 0;
static bool g_truncated = false;
static size_t g_cap = kMaxResults;
static int g_align = 0;              // 0 = type size
static bool g_xor = false;           // hits are XOR-encoded; aux = key
static std::atomic<int> g_freezeMs{80};

// Bumped whenever the hit set changes; invalidates the results-order cache.
static uint64_t g_hitsVersion = 0;
static uint64_t g_cacheVersion = ~0ULL;
static bool g_cacheHasMatch = false;
static uint64_t g_cacheMatchRaw = 0;
static std::vector<size_t> g_cacheOrder;
static size_t g_cacheMatchCount = 0, g_cacheUnreadable = 0;

struct Frozen { Type type; uint64_t raw; long long start; };
// Keyed by (pid, addr): the same address frozen in two processes must not
// overwrite each other, and entries survive re-attach so the UI can resync.
static std::map<std::pair<int,uint64_t>,Frozen> g_frozen;
static std::mutex g_frozenMu;
static std::atomic<bool> g_run{true};
static void freezeLoop() {
    while (g_run) {
        { std::lock_guard<std::mutex> lk(g_frozenMu);
          for (auto it = g_frozen.begin(); it != g_frozen.end(); ) {
              // Auto-stop when the target died, its pid was recycled
              // (starttime changed) or the address went unreadable:
              // hammering a dead/recycled address corrupts whatever
              // now lives there.
              int pid=it->first.first; uint64_t addr=it->first.second;
              uint8_t probe[8];
              bool alive = procStartTime(pid)==it->second.start && it->second.start!=0;
              if (!alive || !readMem(pid, addr, probe, typeSize(it->second.type))) {
                  it = g_frozen.erase(it);
                  continue;
              }
              uint64_t raw=it->second.raw;
              writeMem(pid, addr, &raw, typeSize(it->second.type));
              ++it;
          } }
        usleep(g_freezeMs.load()*1000);
    }
}

// Parallel scan of matching regions. cb(base, buf, total, mainLen, out,
// hitCount) appends to a thread-local hit list; results are merged and
// sorted by address at the end, so ordering matches the old serial scan.
// A chunk that fails as a whole (one guard/unmapped page inside it) is
// retried page by page and only its readable runs are scanned, instead of
// silently dropping up to 4MB of candidates.
static int regionPriority(const Region& r) {
    // Scan native C++/Unity/Unreal heaps FIRST so Unknown scans never burn
    // the candidate cap inside low-address Dalvik/ART Java heaps before
    // reaching high-address [anon:libc_malloc] / [anon:scudo:*] arenas.
    if (r.path.empty() || r.path == "[heap]" ||
        r.path.find("libc_malloc") != std::string::npos ||
        r.path.find("scudo") != std::string::npos) return 0;
    if (r.path.find(".so") != std::string::npos) return 1;
    if (r.path.find("dalvik") != std::string::npos ||
        r.path.find("art-") != std::string::npos) return 3;
    return 2;
}
template <typename F>
static void scanRegions(const std::string& cat, bool needWrite, size_t overlap, F&& cb) {
    struct Chunk { uint64_t addr; size_t want; size_t total; };
    auto maps = readMaps(g_pid);
    std::vector<Region> matched;
    matched.reserve(maps.size());
    for (auto& r : maps) {
        if (regionMatch(r,cat,needWrite)) matched.push_back(r);
    }
    std::stable_sort(matched.begin(), matched.end(), [](const Region& a, const Region& b) {
        return regionPriority(a) < regionPriority(b);
    });
    std::vector<Chunk> chunks;
    for (auto& r : matched) {
        uint64_t addr = r.start;
        while (addr < r.end) {
            size_t want = (size_t)std::min<uint64_t>(kChunk, r.end-addr);
            size_t total = want;
            if (addr+want < r.end) total = std::min<size_t>(want+overlap, (size_t)(r.end-addr));
            chunks.push_back({addr,want,total});
            addr += want;
        }
    }
    unsigned hw = std::thread::hardware_concurrency();
    size_t nThreads = std::max<size_t>(1, std::min<size_t>({hw?hw:4, 8, chunks.size()}));
    std::atomic<size_t> next{0}, hitCount{0};
    std::vector<std::vector<Hit>> locals(nThreads);
    auto worker = [&](size_t tid) {
        std::vector<uint8_t> buf(kChunk + overlap);
        auto& out = locals[tid];
        const size_t page = 4096;
        size_t idx;
        while ((idx=next.fetch_add(1)) < chunks.size()) {
            if (cancelled() || hitCount.load()>=g_cap) return;
            const Chunk& c = chunks[idx];
            if (readMem(g_pid, c.addr, buf.data(), c.total)) {
                cb(c.addr, buf.data(), c.total, c.want, out, hitCount);
                continue;
            }
            // Page-by-page fallback over contiguous readable runs.
            size_t runStart=0; bool inRun=false;
            auto flush=[&](size_t runEnd){
                if (!inRun || runStart>=c.want) return;
                size_t mainLen=std::min(c.want-runStart, runEnd-runStart);
                cb(c.addr+runStart, buf.data()+runStart, runEnd-runStart,
                   mainLen, out, hitCount);
            };
            size_t off=0;
            while (off<c.total) {
                size_t len=std::min(page-((c.addr+off)%page), c.total-off);
                if (readMem(g_pid, c.addr+off, buf.data()+off, len)) {
                    if (!inRun) { inRun=true; runStart=off; }
                } else { flush(off); inRun=false; }
                off+=len;
            }
            flush(c.total);
        }
    };
    if (nThreads==1) worker(0);
    else {
        std::vector<std::thread> pool;
        for (size_t i=0;i<nThreads;i++) pool.emplace_back(worker,i);
        for (auto& t:pool) t.join();
    }
    for (auto& v:locals) g_hits.insert(g_hits.end(),v.begin(),v.end());
    std::sort(g_hits.begin(),g_hits.end(),
              [](const Hit& a,const Hit& b){return a.addr<b.addr;});
    if (g_hits.size()>g_cap) { g_hits.resize(g_cap); g_truncated=true; }
    if (hitCount.load()>=g_cap) g_truncated=true;
}

// Trailing scan options: align=<1|2|4|8> cap=<n>. Returns step for a type size.
static int scanStep(int sz, const std::vector<std::string>& tok) {
    g_cap = kMaxResults; g_align = 0;
    for (auto& t : tok) {
        if (t.rfind("align=",0)==0) g_align = atoi(t.c_str()+6);
        else if (t.rfind("cap=",0)==0) { long long c=atoll(t.c_str()+4); if (c>0) g_cap=(size_t)c; }
    }
    return g_align>0 ? g_align : sz;
}
static std::vector<std::string> split(const std::string& s) {
    std::vector<std::string> out; std::string cur;
    for (char c: s) { if (c==' '||c=='\t') { if(!cur.empty()){out.push_back(cur);cur.clear();} } else cur+=c; }
    if(!cur.empty()) out.push_back(cur);
    return out;
}
static std::string trim(const std::string& s){
    size_t a=s.find_first_not_of(" \t\r\n"), b=s.find_last_not_of(" \t\r\n");
    return a==std::string::npos ? "" : s.substr(a,b-a+1);
}
static void ok(const std::string& extra="") { printf("OK%s%s\n", extra.empty()?"":" ", extra.c_str()); }
static void err(const std::string& m) { printf("ERR %s\n", m.c_str()); }
static void endResp() { printf("END\n"); fflush(stdout); }

// ---------- sysinfo (read as root; app uid cannot see these) ----------
static bool pathExists(const char* p) { return access(p, F_OK) == 0; }
static std::string readFirstLine(const char* p) {
    FILE* f = fopen(p, "r"); if (!f) return "";
    char buf[512] = {0};
    char* r = fgets(buf, sizeof buf, f); fclose(f);
    return r ? trim(buf) : "";
}
static void sysinfo() {
    ok("sysinfo");
    printf("uid=%d\n", (int)getuid());
    std::string enforce = readFirstLine("/sys/fs/selinux/enforce");
    printf("selinux=%s\n", enforce == "1" ? "enforcing"
                           : enforce == "0" ? "permissive" : "unknown");
    // Filesystem evidence only — never guessed.
    const char* mgr = "unknown";
    if (pathExists("/data/adb/ksu") || pathExists("/data/adb/ksud") ||
        pathExists("/data/adb/ksu/bin/ksud"))
        mgr = "KernelSU";
    else if (pathExists("/data/adb/ap") || pathExists("/data/adb/apd"))
        mgr = "APatch";
    else if (pathExists("/data/adb/magisk") || pathExists("/data/adb/magisk.db"))
        mgr = "Magisk";
    printf("rootmanager=%s\n", mgr);
    struct utsname un;
    printf("kernel=%s\n", uname(&un) == 0 ? un.release : "unknown");
}

static std::string procName(int pid) {
    char path[64]; snprintf(path,sizeof path,"/proc/%d/cmdline",pid);
    FILE* f=fopen(path,"rb"); if(!f) return "";
    char buf[512]={0}; size_t n=fread(buf,1,sizeof buf-1,f); fclose(f);
    if (n==0) return "";
    return std::string(buf);
}


// ---------- ARM64 time-scale engine (ptrace remote dlopen + shared mmap ctl) ----------
static constexpr uint64_t kTsCtlMagic = 0x4E58545353484D31ULL;
static constexpr uint32_t kTsCtlVersion = 1;
static constexpr const char* kSpeedLibPath = "/data/local/tmp/libnexscope_speed.so";

struct alignas(8) TimeScaleCtl {
    uint64_t magic;
    uint32_t version;
    std::atomic<uint32_t> hooks;
    std::atomic<uint64_t> seq;
    std::atomic<double> scale;
    uint64_t reserved[4];
};
static_assert(sizeof(TimeScaleCtl) == 64, "TimeScaleCtl must be 64 bytes");

static int g_tsPid = -1;
static long long g_tsPidStart = 0;
static TimeScaleCtl* g_tsCtl = nullptr;
static double g_tsScale = 1.0;

static void closeTimeScaleCtl() {
    if (g_tsCtl) {
        munmap(g_tsCtl, sizeof(TimeScaleCtl));
        g_tsCtl = nullptr;
    }
    g_tsPid = -1;
    g_tsPidStart = 0;
    g_tsScale = 1.0;
}

static uint64_t findModuleBase(int pid, const char* needle) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/maps", pid);
    FILE* f = fopen(path, "r");
    if (!f) return 0;
    char line[512];
    uint64_t base = 0;
    while (fgets(line, sizeof(line), f)) {
        if (!strstr(line, needle)) continue;
        unsigned long long start = 0;
        if (sscanf(line, "%llx-", &start) == 1) {
            if (base == 0 || start < base) base = static_cast<uint64_t>(start);
        }
    }
    fclose(f);
    return base;
}

static uint64_t resolveRemoteSym(int pid, const char* modNeedle, const char* symName) {
    void* handle = dlopen(modNeedle, RTLD_NOW | RTLD_NOLOAD);
    if (!handle) handle = dlopen(modNeedle, RTLD_NOW);
    if (!handle) return 0;
    void* localSym = dlsym(handle, symName);
    if (!localSym) return 0;
    uint64_t localBase = findModuleBase(getpid(), modNeedle);
    uint64_t remoteBase = findModuleBase(pid, modNeedle);
    if (!localBase || !remoteBase) return 0;
    uintptr_t localAddr = reinterpret_cast<uintptr_t>(localSym);
    if (localAddr < localBase) return 0;
    return remoteBase + static_cast<uint64_t>(localAddr - localBase);
}

static bool ensureTimeScaleCtl(int pid, std::string& errOut) {
    if (g_tsCtl && g_tsPid == pid && g_tsPidStart == g_pidStart) return true;
    closeTimeScaleCtl();

    char path[128];
    snprintf(path, sizeof(path), "/data/local/tmp/nexscope_ts_%d.ctl", pid);
    int fd = open(path, O_RDWR | O_CREAT, 0666);
    if (fd < 0) {
        errOut = std::string("failed to open ctl: ") + strerror(errno);
        return false;
    }
    chmod(path, 0666);
    if (ftruncate(fd, static_cast<off_t>(sizeof(TimeScaleCtl))) != 0) {
        close(fd);
        errOut = std::string("ftruncate ctl failed: ") + strerror(errno);
        return false;
    }
    void* mem = mmap(nullptr, sizeof(TimeScaleCtl), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (mem == MAP_FAILED) {
        errOut = std::string("mmap ctl failed: ") + strerror(errno);
        return false;
    }
    auto* ctl = static_cast<TimeScaleCtl*>(mem);
    if (ctl->magic != kTsCtlMagic || ctl->version != kTsCtlVersion) {
        memset(ctl, 0, sizeof(TimeScaleCtl));
        ctl->magic = kTsCtlMagic;
        ctl->version = kTsCtlVersion;
        ctl->hooks.store(0, std::memory_order_relaxed);
        ctl->scale.store(1.0, std::memory_order_relaxed);
        ctl->seq.store(1, std::memory_order_release);
    }
    g_tsCtl = ctl;
    g_tsPid = pid;
    g_tsPidStart = g_pidStart;
    g_tsScale = ctl->scale.load(std::memory_order_relaxed);
    return true;
}

#ifdef __aarch64__
#ifndef NT_ARM_SYSTEM_CALL
#define NT_ARM_SYSTEM_CALL 0x404
#endif

static bool ptraceGetRegs(int pid, struct user_pt_regs& regs) {
    struct iovec iov{&regs, sizeof(regs)};
    return ptrace(PTRACE_GETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &iov) == 0;
}

static bool ptraceSetRegs(int pid, const struct user_pt_regs& regs) {
    struct user_pt_regs copy = regs;
    struct iovec iov{&copy, sizeof(copy)};
    return ptrace(PTRACE_SETREGSET, pid, reinterpret_cast<void*>(NT_PRSTATUS), &iov) == 0;
}

static bool ptraceGetFpRegs(int pid, struct user_fpsimd_state& fp) {
    struct iovec iov{&fp, sizeof(fp)};
    return ptrace(PTRACE_GETREGSET, pid, reinterpret_cast<void*>(NT_FPREGSET), &iov) == 0;
}

static bool ptraceSetFpRegs(int pid, const struct user_fpsimd_state& fp) {
    struct user_fpsimd_state copy = fp;
    struct iovec iov{&copy, sizeof(copy)};
    return ptrace(PTRACE_SETREGSET, pid, reinterpret_cast<void*>(NT_FPREGSET), &iov) == 0;
}

static void ptraceCancelSyscall(int pid) {
    int sysno = -1;
    struct iovec iov{&sysno, sizeof(sysno)};
    ptrace(PTRACE_SETREGSET, pid, reinterpret_cast<void*>(NT_ARM_SYSTEM_CALL), &iov);
}

static bool ptraceRemoteCall(
    int pid,
    const struct user_pt_regs& savedRegs,
    uint64_t fnAddr,
    const uint64_t* args,
    int argc,
    uint64_t& retVal,
    std::string& errOut) {
    struct user_pt_regs callRegs = savedRegs;
    for (int i = 0; i < argc && i < 6; ++i) callRegs.regs[i] = args[i];
    callRegs.regs[30] = 0; // LR = 0 traps via SIGSEGV on return
    callRegs.pc = fnAddr;
    // Leave a 512-byte guard below the interrupted frame and 16-byte align for AAPCS64.
    callRegs.sp = (savedRegs.sp - 512ULL) & ~0xFULL;
    ptraceCancelSyscall(pid);

    if (!ptraceSetRegs(pid, callRegs)) {
        errOut = std::string("PTRACE_SETREGSET failed: ") + strerror(errno);
        return false;
    }
    if (ptrace(PTRACE_CONT, pid, nullptr, nullptr) != 0) {
        errOut = std::string("PTRACE_CONT failed: ") + strerror(errno);
        return false;
    }

    for (int tries = 0; tries < 64; ++tries) {
        int status = 0;
        pid_t w = waitpid(pid, &status, WUNTRACED);
        if (w < 0) {
            errOut = std::string("waitpid failed: ") + strerror(errno);
            return false;
        }
        if (!WIFSTOPPED(status)) {
            errOut = "target exited during remote call";
            return false;
        }
        int sig = WSTOPSIG(status);
        struct user_pt_regs cur{};
        if (!ptraceGetRegs(pid, cur)) {
            errOut = "PTRACE_GETREGSET after stop failed";
            return false;
        }
        if (sig == SIGSEGV && cur.pc == 0) {
            retVal = cur.regs[0];
            return true;
        }
        if (sig == SIGSTOP || sig == SIGTRAP) {
            if (ptrace(PTRACE_CONT, pid, nullptr, nullptr) != 0) {
                errOut = "PTRACE_CONT resume failed";
                return false;
            }
            continue;
        }
        // Forward unrelated signal and keep waiting.
        if (ptrace(PTRACE_CONT, pid, nullptr, reinterpret_cast<void*>(static_cast<uintptr_t>(sig))) != 0) {
            errOut = "PTRACE_CONT signal forward failed";
            return false;
        }
    }
    errOut = "remote call did not return";
    return false;
}

static bool injectSpeedLib(int pid, std::string& errOut) {
    if (findModuleBase(pid, "libnexscope_speed.so") != 0) return true;
    struct stat st{};
    if (stat(kSpeedLibPath, &st) != 0) {
        errOut = "libnexscope_speed.so not deployed";
        return false;
    }
    uint64_t rMmap = resolveRemoteSym(pid, "libc.so", "mmap");
    uint64_t rMunmap = resolveRemoteSym(pid, "libc.so", "munmap");
    uint64_t rDlopen = resolveRemoteSym(pid, "libdl.so", "dlopen");
    uint64_t rDlerror = resolveRemoteSym(pid, "libdl.so", "dlerror");
    if (!rMmap || !rMunmap || !rDlopen) {
        errOut = "failed to resolve remote libc/libdl symbols";
        return false;
    }

    if (ptrace(PTRACE_ATTACH, pid, nullptr, nullptr) != 0) {
        errOut = std::string("PTRACE_ATTACH failed: ") + strerror(errno);
        return false;
    }
    int status = 0;
    if (waitpid(pid, &status, WUNTRACED) < 0 || !WIFSTOPPED(status)) {
        ptrace(PTRACE_DETACH, pid, nullptr, nullptr);
        errOut = "waitpid after attach failed";
        return false;
    }

    struct user_pt_regs savedRegs{};
    struct user_fpsimd_state savedFp{};
    bool hasFp = false;
    bool ok = false;
    uint64_t remoteBuf = 0;
    if (!ptraceGetRegs(pid, savedRegs)) {
        errOut = "PTRACE_GETREGSET failed";
    } else {
        hasFp = ptraceGetFpRegs(pid, savedFp);
        uint64_t mmapArgs[6] = {
            0, 4096, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS,
            static_cast<uint64_t>(-1), 0
        };
        if (ptraceRemoteCall(pid, savedRegs, rMmap, mmapArgs, 6, remoteBuf, errOut)) {
            if (remoteBuf == 0 || remoteBuf == static_cast<uint64_t>(-1)) {
                errOut = "remote mmap returned MAP_FAILED";
            } else {
                size_t pathLen = strlen(kSpeedLibPath) + 1;
                if (!writeMem(pid, remoteBuf, kSpeedLibPath, pathLen)) {
                    errOut = "failed to write library path to target";
                } else {
                    uint64_t dlArgs[2] = {remoteBuf, RTLD_NOW | RTLD_LOCAL};
                    uint64_t dlHandle = 0;
                    if (ptraceRemoteCall(pid, savedRegs, rDlopen, dlArgs, 2, dlHandle, errOut)) {
                        if (dlHandle != 0) {
                            ok = true;
                        } else {
                            errOut = "remote dlopen returned null";
                            if (rDlerror) {
                                uint64_t errPtr = 0;
                                std::string dummy;
                                if (ptraceRemoteCall(pid, savedRegs, rDlerror, nullptr, 0, errPtr, dummy) && errPtr != 0) {
                                    char msg[192] = {0};
                                    if (readMem(pid, errPtr, msg, sizeof(msg) - 1) && msg[0]) {
                                        errOut = std::string("dlopen: ") + msg;
                                    }
                                }
                            }
                        }
                    }
                }
                uint64_t unmapArgs[2] = {remoteBuf, 4096};
                uint64_t unmapRet = 0;
                std::string dummy;
                ptraceRemoteCall(pid, savedRegs, rMunmap, unmapArgs, 2, unmapRet, dummy);
            }
        }
        if (hasFp) ptraceSetFpRegs(pid, savedFp);
        ptraceSetRegs(pid, savedRegs);
    }
    ptrace(PTRACE_DETACH, pid, nullptr, nullptr);
    return ok;
}
#else
static bool injectSpeedLib(int /*pid*/, std::string& errOut) {
    errOut = "timescale injection is only supported on arm64";
    return false;
}
#endif

static bool applyTimeScale(double scale, std::string& infoOut, std::string& errOut) {
    if (!targetAlive()) {
        errOut = "target process changed — reattach";
        return false;
    }
    if (!std::isfinite(scale) || scale < 0.1 || scale > 10.0) {
        errOut = "scale out of range (0.1..10.0)";
        return false;
    }
    bool alreadyLoaded = (findModuleBase(g_pid, "libnexscope_speed.so") != 0);
    if (!alreadyLoaded && std::fabs(scale - 1.0) < 1e-4) {
        g_tsScale = 1.0;
        infoOut = "1.0 hooks=0";
        return true;
    }
    if (!ensureTimeScaleCtl(g_pid, errOut)) return false;
    if (!alreadyLoaded) {
        if (!injectSpeedLib(g_pid, errOut)) return false;
    }
    g_tsCtl->scale.store(scale, std::memory_order_relaxed);
    g_tsCtl->seq.fetch_add(1, std::memory_order_release);
    g_tsScale = scale;
    uint32_t hooks = g_tsCtl->hooks.load(std::memory_order_acquire);
    char buf[64];
    snprintf(buf, sizeof(buf), "%.1f hooks=%u", scale, hooks);
    infoOut = buf;
    return true;
}


// ============================================================================
// Upgrade #1 & #4: Full-RAM Disk-Backed Snapshot (up to 512 MB) for Unknown,
// XOR-auto, and Encrypted (XOR + Offset + Inverted + Linear Multiplier) scans.
// ============================================================================
static const char* kSnapPath = "/data/local/tmp/nexscope_snap.bin";
static const uint64_t kSnapMaxBytes = 512ULL << 20;

struct SnapChunk {
    uint64_t addr;
    uint32_t len;
    uint64_t fileOff;
};
static bool g_snapActive = false;
static std::string g_snapMode; // "unknown" | "xorauto" | "encrypted"
static uint64_t g_snapPlain = 0;
static int g_snapStep = 4;
static size_t g_snapTotalSlots = 0;
static std::vector<SnapChunk> g_snapChunks;

static void clearSnapshot() {
    g_snapActive = false;
    g_snapMode.clear();
    g_snapPlain = 0;
    g_snapTotalSlots = 0;
    g_snapChunks.clear();
    unlink(kSnapPath);
}

static bool takeFullSnapshot(const std::string& cat, Type t, int step,
                             const std::string& mode, uint64_t plain,
                             bool& truncatedOut) {
    clearSnapshot();
    truncatedOut = false;
    FILE* fp = fopen(kSnapPath, "wb");
    if (!fp) return false;
    auto maps = readMaps(g_pid);
    std::vector<Region> matched;
    matched.reserve(maps.size());
    for (auto& r : maps) {
        if (regionMatch(r, cat, true)) matched.push_back(r);
    }
    std::stable_sort(matched.begin(), matched.end(), [](const Region& a, const Region& b) {
        return regionPriority(a) < regionPriority(b);
    });
    const size_t kBufSz = 1u << 20;
    std::vector<uint8_t> buf(kBufSz);
    uint64_t written = 0;
    int sz = typeSize(t);
    size_t totalSlots = 0;
    for (auto& r : matched) {
        if (cancelled()) break;
        uint64_t addr = r.start;
        while (addr < r.end) {
            if (cancelled()) break;
            if (written >= kSnapMaxBytes) { truncatedOut = true; break; }
            size_t want = (size_t)std::min<uint64_t>(kBufSz, r.end - addr);
            if (written + want > kSnapMaxBytes) {
                want = (size_t)(kSnapMaxBytes - written);
                truncatedOut = true;
            }
            if (readMem(g_pid, addr, buf.data(), want)) {
                if (fwrite(buf.data(), 1, want, fp) != want) {
                    fclose(fp); clearSnapshot(); return false;
                }
                g_snapChunks.push_back({addr, (uint32_t)want, written});
                written += want;
                if (want >= (size_t)sz) totalSlots += ((want - sz) / step) + 1;
            }
            addr += want;
        }
        if (truncatedOut) break;
    }
    fclose(fp);
    g_snapActive = true;
    g_snapMode = mode;
    g_snapPlain = plain;
    g_snapStep = step;
    g_snapTotalSlots = totalSlots;
    return true;
}

static bool refineFromSnapshot(const std::string& mode, uint64_t want,
                               const std::vector<std::string>& tok) {
    FILE* fp = fopen(kSnapPath, "rb");
    if (!fp) { clearSnapshot(); return false; }
    int sz = typeSize(g_type);
    int step = std::max(1, g_snapStep);
    uint64_t mask = sz == 8 ? ~0ULL : ((1ULL << (sz * 8)) - 1);
    double w = rawAsDouble(g_type, want);
    double tol = (mode == "fuzzy" && tok.size() >= 4) ? strtod(tok[3].c_str(), nullptr) : 0.0;
    double hi = 0.0;
    if (mode == "range" && tok.size() >= 4) {
        bool p2 = false; uint64_t hiR = parseRaw(g_type, tok[3], p2);
        hi = rawAsDouble(g_type, hiR);
    }
    std::vector<uint8_t> oldBuf, curBuf;
    std::vector<Hit> out;
    out.reserve(65536);
    bool isXorAuto = (g_snapMode == "xorauto");
    bool isEncrypted = (g_snapMode == "encrypted");
    bool xorDetected = isXorAuto;
    int64_t dPlain = (int64_t)want - (int64_t)g_snapPlain;

    for (auto& sc : g_snapChunks) {
        if (cancelled() || out.size() >= g_cap) break;
        oldBuf.resize(sc.len);
        curBuf.resize(sc.len);
        if (fseeko(fp, (off_t)sc.fileOff, SEEK_SET) != 0) break;
        if (fread(oldBuf.data(), 1, sc.len, fp) != sc.len) break;
        if (!readMem(g_pid, sc.addr, curBuf.data(), sc.len)) continue;
        for (size_t i = 0; i + sz <= sc.len; i += step) {
            uint64_t oldRaw = loadRaw(oldBuf.data() + i, g_type);
            uint64_t curRaw = loadRaw(curBuf.data() + i, g_type);
            bool keep = false;
            uint64_t aux = 0;
            if (isXorAuto && mode == "exact") {
                uint64_t key = (oldRaw ^ g_snapPlain) & mask;
                if (((curRaw ^ key) & mask) == (want & mask)) {
                    keep = true;
                    aux = key;
                }
            } else if (isEncrypted && mode == "exact") {
                // Match ANY of: XOR key, constant offset (+k / inverted -k), or integer multiplier (*k)
                uint64_t key = (oldRaw ^ g_snapPlain) & mask;
                if (oldRaw != curRaw && ((curRaw ^ key) & mask) == (want & mask)) {
                    keep = true; aux = key; xorDetected = true;
                } else if (dPlain != 0 && g_type != T_F32 && g_type != T_F64) {
                    int64_t oS = (g_type == T_I32) ? (int64_t)(int32_t)oldRaw : (int64_t)oldRaw;
                    int64_t cS = (g_type == T_I32) ? (int64_t)(int32_t)curRaw : (int64_t)curRaw;
                    int64_t diff = cS - oS;
                    if (diff == dPlain || diff == -dPlain) {
                        keep = true; aux = 0;
                    } else if (diff != 0 && (diff % dPlain) == 0) {
                        int64_t k = diff / dPlain;
                        if (k >= -10000 && k <= 10000) { keep = true; aux = 0; }
                    }
                }
            } else {
                double c = rawAsDouble(g_type, curRaw);
                double o = rawAsDouble(g_type, oldRaw);
                if (mode == "exact") keep = (g_type == T_F32 || g_type == T_F64) ? c == w : curRaw == want;
                else if (mode == "changed") keep = curRaw != oldRaw;
                else if (mode == "unchanged") keep = curRaw == oldRaw;
                else if (mode == "increased") keep = c > o;
                else if (mode == "decreased") keep = c < o;
                else if (mode == "greater") keep = c > w;
                else if (mode == "less") keep = c < w;
                else if (mode == "fuzzy") keep = std::isfinite(c) && std::fabs(c - w) <= tol;
                else if (mode == "range") keep = c >= std::min(w, hi) && c <= std::max(w, hi);
            }
            if (keep) {
                out.push_back({sc.addr + i, curRaw, aux});
                if (out.size() >= g_cap) { g_truncated = true; break; }
            }
        }
    }
    fclose(fp);
    if (!cancelled()) {
        g_hits.swap(out);
        g_xor = isXorAuto || (isEncrypted && xorDetected && !g_hits.empty() && g_hits[0].aux != 0);
        g_hitsVersion++;
        clearSnapshot();
    }
    return true;
}

// ============================================================================
// Upgrade #2: ARM64 Hardware Watchpoint ("What writes to this address")
// ============================================================================
#ifndef NT_ARM_HW_WATCH
#define NT_ARM_HW_WATCH 0x403
#endif

struct WatchHit {
    uint64_t pc;
    uint32_t insn;
    uint64_t x0, x1, x8;
    uint32_t count;
};

static std::vector<int> listThreads(int pid) {
    std::vector<int> tids;
    char p[64]; snprintf(p, sizeof p, "/proc/%d/task", pid);
    DIR* d = opendir(p); if (!d) return tids;
    while (auto* e = readdir(d)) {
        int tid = atoi(e->d_name);
        if (tid > 0) tids.push_back(tid);
    }
    closedir(d);
    std::sort(tids.begin(), tids.end());
    if (tids.size() > 64) tids.resize(64);
    return tids;
}

static bool setArm64Watch(int tid, uint64_t addr, bool enable) {
    struct user_hwdebug_state dreg;
    memset(&dreg, 0, sizeof dreg);
    struct iovec iov = { &dreg, sizeof dreg };
    if (ptrace(PTRACE_GETREGSET, tid, (void*)NT_ARM_HW_WATCH, &iov) < 0) return false;
    if (enable) {
        dreg.dbg_regs[0].addr = addr & ~7ULL;
        // BAS = 0xFF (8 bytes), LSC = 2 (store/write), PAC = 2 (EL0 user), E = 1
        dreg.dbg_regs[0].ctrl = (0xFFU << 5) | (2U << 3) | (2U << 1) | 1U;
    } else {
        dreg.dbg_regs[0].addr = 0;
        dreg.dbg_regs[0].ctrl = 0;
    }
    iov.iov_len = offsetof(struct user_hwdebug_state, dbg_regs) + sizeof(dreg.dbg_regs[0]);
    return ptrace(PTRACE_SETREGSET, tid, (void*)NT_ARM_HW_WATCH, &iov) == 0;
}

static std::vector<WatchHit> runHardwareWatch(uint64_t targetAddr, int timeoutSec, std::string& emsg) {
    std::vector<WatchHit> hits;
    auto tids = listThreads(g_pid);
    if (tids.empty()) { emsg = "no threads"; return hits; }
    std::vector<int> attached;
    for (int tid : tids) {
        if (ptrace(PTRACE_SEIZE, tid, 0, 0) < 0) continue;
        if (ptrace(PTRACE_INTERRUPT, tid, 0, 0) < 0) {
            ptrace(PTRACE_DETACH, tid, 0, 0);
            continue;
        }
        int st = 0;
        if (waitpid(tid, &st, __WALL) <= 0) {
            ptrace(PTRACE_DETACH, tid, 0, 0);
            continue;
        }
        if (setArm64Watch(tid, targetAddr, true)) {
            attached.push_back(tid);
        } else {
            ptrace(PTRACE_DETACH, tid, 0, 0);
            continue;
        }
        ptrace(PTRACE_CONT, tid, 0, 0);
    }
    if (attached.empty()) {
        emsg = "hardware watchpoint unsupported by kernel/device";
        return hits;
    }

    auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(std::max(1, std::min(timeoutSec, 20)));
    std::map<uint64_t, WatchHit> byPc;
    while (std::chrono::steady_clock::now() < deadline && !cancelled() && byPc.size() < 16) {
        int st = 0;
        pid_t tid = waitpid(-1, &st, __WALL | WNOHANG);
        if (tid <= 0) {
            usleep(5000);
            continue;
        }
        if (WIFEXITED(st) || WIFSIGNALED(st)) {
            attached.erase(std::remove(attached.begin(), attached.end(), tid), attached.end());
            continue;
        }
        if (WIFSTOPPED(st)) {
            int sig = WSTOPSIG(st);
            if (sig == SIGTRAP) {
                struct user_pt_regs regs;
                memset(&regs, 0, sizeof regs);
                struct iovec iov = { &regs, sizeof regs };
                if (ptrace(PTRACE_GETREGSET, tid, (void*)NT_PRSTATUS, &iov) == 0) {
                    uint64_t pc = regs.pc;
                    auto it = byPc.find(pc);
                    if (it != byPc.end()) {
                        it->second.count++;
                    } else {
                        uint32_t insn = 0;
                        readMem(g_pid, pc, &insn, 4);
                        byPc[pc] = { pc, insn, regs.regs[0], regs.regs[1], regs.regs[8], 1 };
                    }
                }
                // Step 1 instruction with watchpoint disabled so we don't re-trap infinitely.
                setArm64Watch(tid, targetAddr, false);
                ptrace(PTRACE_SINGLESTEP, tid, 0, 0);
                int st2 = 0;
                waitpid(tid, &st2, __WALL);
                setArm64Watch(tid, targetAddr, true);
                ptrace(PTRACE_CONT, tid, 0, 0);
            } else {
                ptrace(PTRACE_CONT, tid, 0, (void*)(long)sig);
            }
        }
    }

    // Always clean up watchpoints and detach every thread!
    for (int tid : attached) {
        ptrace(PTRACE_INTERRUPT, tid, 0, 0);
        int st = 0;
        for (int tries = 0; tries < 20; tries++) {
            pid_t w = waitpid(tid, &st, __WALL | WNOHANG);
            if (w == tid) break;
            usleep(2000);
        }
        setArm64Watch(tid, targetAddr, false);
        ptrace(PTRACE_DETACH, tid, 0, 0);
    }

    for (auto& kv : byPc) hits.push_back(kv.second);
    std::sort(hits.begin(), hits.end(), [](const WatchHit& a, const WatchHit& b) {
        return a.count > b.count;
    });
    return hits;
}

// ============================================================================
// Upgrade #3: Live ARM64 Code Patching (with 1-tap Restore)
// ============================================================================
static std::map<std::pair<int, uint64_t>, std::vector<uint8_t>> g_codePatches;

static bool parseHexBytes(const std::string& hex, std::vector<uint8_t>& out) {
    out.clear();
    if (hex.empty() || (hex.size() % 2) != 0) return false;
    for (size_t i = 0; i < hex.size(); i += 2) {
        char* end = nullptr;
        unsigned long b = strtoul(hex.substr(i, 2).c_str(), &end, 16);
        if (!end || *end != '\0' || b > 255) return false;
        out.push_back((uint8_t)b);
    }
    return !out.empty();
}

static std::string toHexBytes(const std::vector<uint8_t>& v) {
    std::string out; out.reserve(v.size() * 2);
    char b[4];
    for (uint8_t x : v) { snprintf(b, sizeof b, "%02x", x); out += b; }
    return out;
}

int main() {
    setvbuf(stdout,nullptr,_IOLBF,0);
    std::thread freezer(freezeLoop);
    // Reader thread: queues command lines for the main thread, except
    // "cancel", which is fire-and-forget (no response, so the protocol
    // stays in sync) and flags the running scan/refine to stop. Without
    // this a long scan could never be interrupted, because the main
    // thread would not read stdin until it finished.
    std::queue<std::string> queue;
    std::mutex queueMu;
    std::condition_variable queueCv;
    bool stdinDone=false;
    std::thread reader([&]{
        char* rawLine=nullptr; size_t cap=0; ssize_t len;
        while ((len=getline(&rawLine,&cap,stdin))>=0) {
            std::string l=trim(std::string(rawLine,(size_t)len));
            if (l.empty()) continue;
            if (l=="cancel") { g_cancelSeq=g_scanSeq.load(); continue; }
            { std::string first=l.substr(0,l.find(' '));
              if (first=="scan"||first=="aob"||first=="text"||
                  first=="refine"||first=="pointer"||first=="ptrchain") g_scanSeq++; }
            { std::lock_guard<std::mutex> lk(queueMu); queue.push(l); }
            queueCv.notify_one();
        }
        { std::lock_guard<std::mutex> lk(queueMu); stdinDone=true; }
        queueCv.notify_one();
    });
    reader.detach();
    std::string line;
    while (true) {
        { std::unique_lock<std::mutex> lk(queueMu);
          queueCv.wait(lk,[&]{ return !queue.empty() || stdinDone; });
          if (queue.empty()) break;
          line=queue.front(); queue.pop(); }
        auto tok = split(line);
        const std::string& cmd = tok[0];
        if (cmd=="scan"||cmd=="aob"||cmd=="text"||cmd=="refine"||cmd=="pointer"||cmd=="ptrchain"||cmd=="watch")
            g_activeSeq++;

        if (cmd=="quit") { ok(); endResp(); break; }
        else if (cmd=="ping") { ok("pong uid="+std::to_string(getuid())); }
        else if (cmd=="sysinfo") { sysinfo(); }
        else if (cmd=="list") {
            struct P{int pid;int uid;int oom;std::string name;};
            std::vector<P> ps;
            DIR* d=opendir("/proc");
            if (d) { struct dirent* e; while((e=readdir(d))) {
                if (!isdigit((unsigned char)e->d_name[0])) continue;
                int pid=atoi(e->d_name); std::string name=procName(pid);
                if (name.empty()) continue;
                int uid=-1; char path[64]; snprintf(path,sizeof path,"/proc/%d/status",pid);
                FILE* f=fopen(path,"r"); char l[256];
                if (f) { while(fgets(l,sizeof l,f)) if(sscanf(l,"Uid: %d",&uid)==1) break; fclose(f); }
                int oom=1000; snprintf(path,sizeof path,"/proc/%d/oom_score_adj",pid);
                f=fopen(path,"r"); if (f) { if (fscanf(f,"%d",&oom)!=1) oom=1000; fclose(f); }
                ps.push_back({pid,uid,oom,name});
            } closedir(d); }
            std::sort(ps.begin(),ps.end(),[](const P&a,const P&b){return a.name<b.name;});
            ok(std::to_string(ps.size()));
            for (auto&p:ps) printf("%d\t%d\t%d\t%s\n",p.pid,p.uid,p.oom,p.name.c_str());
        }
        else if (cmd=="attach" && tok.size()>=2) {
            int pid=atoi(tok[1].c_str());
            std::string name=procName(pid);
            if (name.empty()) err("no such process");
            else { closeMem(); if (g_pid!=pid) closeTimeScaleCtl();
                   g_pid=pid; g_pidStart=procStartTime(pid);
                   g_hits.clear(); g_hitsVersion++;
                   ok(std::to_string(pid)+" "+name); }
        }
        else if (g_pid<0 && cmd!="ping" && cmd!="list" && cmd!="sysinfo") err("not attached");
        else if (cmd=="maps") {
            auto maps=readMaps(g_pid); ok(std::to_string(maps.size()));
            for (auto&r:maps) printf("%llx-%llx\t%s\t%s\n",(unsigned long long)r.start,
                (unsigned long long)r.end,r.perms,r.path.c_str());
        }
        else if (cmd=="scan" && tok.size()>=4) {
            Type t; if(!parseType(tok[1],t)) { err("bad type"); endResp(); continue; }
            clearSnapshot(); g_type=t; g_bytesLen=0; g_hits.clear(); g_truncated=false; g_xor=false; g_hitsVersion++;
            const std::string& cat=tok[2]; const std::string& mode=tok[3];
            int sz=typeSize(t);
            int step=scanStep(sz,tok);
            auto valAt=[&](const uint8_t* buf,size_t i){ return loadRaw(buf+i,t); };
            if (mode=="exact" && tok.size()>=5) {
                bool pok; uint64_t want=parseRaw(t,tok[4],pok);
                if(!pok){err("bad value");endResp();continue;}
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)==want) { out.push_back({base+i,want,0});
                            if(hitCount.fetch_add(1)+1>=g_cap) return; }
                    }});
            } else if (mode=="unknown") {
                bool snapTrunc = false;
                if (takeFullSnapshot(cat, t, step, "unknown", 0, snapTrunc)) {
                    g_truncated = snapTrunc;
                    ok(std::to_string(g_snapTotalSlots) + " snapshot" + (snapTrunc ? " truncated" : "") + (cancelled() ? " cancelled" : ""));
                    endResp(); continue;
                }
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        out.push_back({base+i,valAt(buf,i),0});
                        if(hitCount.fetch_add(1)+1>=g_cap) return;
                    }});
            } else if (mode=="range" && tok.size()>=6) {
                bool p1,p2; uint64_t loR=parseRaw(t,tok[4],p1), hiR=parseRaw(t,tok[5],p2);
                if(!p1||!p2){err("bad range");endResp();continue;}
                double lo=rawAsDouble(t,loR), hi=rawAsDouble(t,hiR);
                if (lo>hi) std::swap(lo,hi);
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t raw=valAt(buf,i); double v=rawAsDouble(t,raw);
                        if (v>=lo && v<=hi) { out.push_back({base+i,raw,0});
                            if(hitCount.fetch_add(1)+1>=g_cap) return; }
                    }});
            } else if (mode=="fuzzy" && tok.size()>=6) {
                bool pok; uint64_t wantR=parseRaw(t,tok[4],pok);
                double tol=strtod(tok[5].c_str(),nullptr);
                if(!pok||tol<0){err("bad fuzzy");endResp();continue;}
                double want=rawAsDouble(t,wantR);
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t raw=valAt(buf,i); double v=rawAsDouble(t,raw);
                        if (std::isfinite(v) && std::fabs(v-want)<=tol) {
                            out.push_back({base+i,raw,0});
                            if(hitCount.fetch_add(1)+1>=g_cap) return; }
                    }});
            } else if (mode=="xor" && tok.size()>=6) {
                // Stored = plain XOR key (key supplied, decimal or 0x hex).
                bool pok; uint64_t plain=parseRaw(t,tok[4],pok);
                uint64_t key=strtoull(tok[5].c_str(),nullptr,0);
                if(!pok){err("bad value");endResp();continue;}
                uint64_t mask = sz==8 ? ~0ULL : ((1ULL<<(sz*8))-1);
                key &= mask; uint64_t stored=(plain^key)&mask;
                g_xor=true;
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)==stored) { out.push_back({base+i,stored,key});
                            if(hitCount.fetch_add(1)+1>=g_cap) return; }
                    }});
            } else if ((mode=="xorauto" || mode=="encrypted") && tok.size()>=5) {
                bool pok; uint64_t plain=parseRaw(t,tok[4],pok);
                if(!pok){err("bad value");endResp();continue;}
                bool snapTrunc = false;
                if (takeFullSnapshot(cat, t, step, mode, plain, snapTrunc)) {
                    g_truncated = snapTrunc;
                    if (mode=="xorauto") g_xor = true;
                    ok(std::to_string(g_snapTotalSlots) + " snapshot" + (snapTrunc ? " truncated" : "") + (cancelled() ? " cancelled" : ""));
                    endResp(); continue;
                }
                g_xor = (mode=="xorauto");
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t stored=valAt(buf,i);
                        out.push_back({base+i,stored,stored^plain});
                        if(hitCount.fetch_add(1)+1>=g_cap) return;
                    }});
            } else if (mode=="group" && tok.size()>=5) {
                std::vector<uint64_t> vals; bool pok=true;
                std::string s=tok[4]; size_t pos=0;
                while (pos<=s.size()) { size_t c=s.find(',',pos);
                    std::string part=s.substr(pos,c==std::string::npos?std::string::npos:c-pos);
                    bool p2; vals.push_back(parseRaw(t,part,p2)); pok=pok&&p2;
                    if(c==std::string::npos) break; pos=c+1; }
                if(!pok||vals.size()<2){err("bad group");endResp();continue;}
                const size_t window=256;
                scanRegions(cat,true,window,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)!=vals[0]) continue;
                        bool all=true;
                        for (size_t v=1;v<vals.size()&&all;v++) {
                            bool found=false;
                            for (size_t j=i;j+sz<=total && j<i+window;j+=sz)
                                if (valAt(buf,j)==vals[v]) { found=true; break; }
                            all=found;
                        }
                        if (all) { out.push_back({base+i,vals[0],0});
                            if(hitCount.fetch_add(1)+1>=g_cap) return; }
                    }});
            } else { err("bad scan mode"); endResp(); continue; }
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":"")+(cancelled()?" cancelled":""));
        }
        else if (cmd=="aob" && tok.size()>=3) {
            const std::string& cat=tok[1];
            std::vector<int> pat;
            std::string s=tok[2];
            for (size_t i=0;i+1<s.size();i+=2) {
                if (s[i]=='?'&&s[i+1]=='?') pat.push_back(-1);
                else pat.push_back((int)strtol(s.substr(i,2).c_str(),nullptr,16));
            }
            if (pat.empty()) { err("bad pattern"); endResp(); continue; }
            g_type=T_BYTES; g_bytesLen=(int)pat.size(); g_hits.clear(); g_truncated=false; g_xor=false; g_hitsVersion++; scanStep(1,tok);
            scanRegions(cat,false,pat.size(),[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                for (size_t i=0;i+pat.size()<=total && i<mainLen;i++) {
                    bool m=true;
                    for (size_t j=0;j<pat.size();j++) if (pat[j]>=0 && buf[i+j]!=(uint8_t)pat[j]) { m=false; break; }
                    if (m) { uint64_t raw=0; memcpy(&raw,buf+i,std::min<size_t>(pat.size(),8));
                        out.push_back({base+i,raw});
                        if(hitCount.fetch_add(1)+1>=g_cap) return; }
                }});
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":"")+(cancelled()?" cancelled":""));
        }
        else if (cmd=="text" && tok.size()>=4) {
            const std::string& cat=tok[1]; bool utf16 = tok[2]=="utf16";
            size_t p1=line.find(tok[2]); std::string text=trim(line.substr(p1+tok[2].size()));
            std::vector<uint8_t> pat;
            for (char c: text) { pat.push_back((uint8_t)c); if(utf16) pat.push_back(0); }
            if (pat.empty()) { err("empty text"); endResp(); continue; }
            g_type=T_BYTES; g_bytesLen=(int)pat.size(); g_hits.clear(); g_truncated=false; g_xor=false; g_hitsVersion++; scanStep(1,tok);
            scanRegions(cat,false,pat.size(),[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                for (size_t i=0;i+pat.size()<=total && i<mainLen;i++) {
                    if (memcmp(buf+i,pat.data(),pat.size())==0) {
                        out.push_back({base+i,0});
                        if(hitCount.fetch_add(1)+1>=g_cap) return; }
                }});
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":"")+(cancelled()?" cancelled":""));
        }
        else if (cmd=="refine" && tok.size()>=2) {
            const std::string& mode=tok[1];
            bool pok=true; uint64_t want=0;
            if (tok.size()>=3) want=parseRaw(g_type,tok[2],pok);
            if ((mode=="exact"||mode=="greater"||mode=="less"||mode=="fuzzy"||mode=="range") && !pok) { err("bad value"); endResp(); continue; }
            if (g_snapActive) {
                refineFromSnapshot(mode, want, tok);
                ok(std::to_string(g_hits.size()) + (g_truncated ? " truncated" : "") + (cancelled() ? " cancelled" : ""));
                endResp(); continue;
            }
           
            std::vector<Hit> next; next.reserve(g_hits.size());
            int sz = g_type==T_BYTES ? std::max(1,g_bytesLen) : typeSize(g_type);
            // Window-cached reads: hits are ascending, so one 256KB read serves
            // many hits instead of a syscall per hit (matters at millions).
            const size_t kWin = 256u<<10;
            std::vector<uint8_t> win(kWin);
            uint64_t winStart = ~0ULL; size_t winLen = 0;
            size_t refineIdx=0;
            for (auto& h : g_hits) {
                if ((++refineIdx & 0x3FFF)==0 && cancelled()) break;
                uint8_t buf[64]; if (sz>64) continue;
                if (h.addr>=winStart && h.addr+sz<=winStart+winLen) {
                    memcpy(buf, win.data()+(h.addr-winStart), sz);
                } else {
                    uint64_t base = h.addr & ~0xFFFULL;
                    if (readMem(g_pid, base, win.data(), kWin)) {
                        winStart=base; winLen=kWin;
                        memcpy(buf, win.data()+(h.addr-winStart), sz);
                    } else if (!readMem(g_pid,h.addr,buf,sz)) continue;
                }
                uint64_t cur = g_type==T_BYTES ? 0 : loadRaw(buf,g_type);
                if (g_type==T_BYTES) memcpy(&cur,buf,std::min(sz,8));
                bool keep=false;
                // In XOR mode compare decrypted values; exact refine predicts
                // stored == newPlain ^ key, isolating the real encrypted slot.
                uint64_t curPlain = g_xor ? (cur ^ h.aux) : cur;
                uint64_t oldPlain = g_xor ? (h.raw ^ h.aux) : h.raw;
                double c=rawAsDouble(g_type,curPlain), o=rawAsDouble(g_type,oldPlain), w=rawAsDouble(g_type,want);
                if (mode=="exact") keep = (g_type==T_F32||g_type==T_F64) ? c==w : curPlain==want;
                else if (mode=="changed") keep = cur!=h.raw;
                else if (mode=="unchanged") keep = cur==h.raw;
                else if (mode=="increased") keep = c>o;
                else if (mode=="decreased") keep = c<o;
                else if (mode=="greater") keep = c>w;
                else if (mode=="less") keep = c<w;
                else if (mode=="fuzzy" && tok.size()>=4) {
                    double tol=strtod(tok[3].c_str(),nullptr);
                    keep = std::isfinite(c) && std::fabs(c-w)<=tol;
                } else if (mode=="range" && tok.size()>=4) {
                    bool p2; uint64_t hiR=parseRaw(g_type,tok[3],p2);
                    double hi=rawAsDouble(g_type,hiR);
                    keep = p2 && c>=std::min(w,hi) && c<=std::max(w,hi);
                }
                if (keep) next.push_back({h.addr,cur,h.aux});
            }
            if (cancelled()) {
                // Cancelled refine keeps the previous candidate set intact.
                ok(std::to_string(g_hits.size())+" cancelled");
            } else {
                g_hits.swap(next); g_hitsVersion++;
                ok(std::to_string(g_hits.size()));
            }
        }
        else if (cmd=="count") ok(std::to_string(g_snapActive ? g_snapTotalSlots : g_hits.size()));
        else if (cmd=="alive") ok(targetAlive()?"1":"0");
        else if (cmd=="results" && tok.size()>=3) {
            size_t off=(size_t)atoll(tok[1].c_str()), lim=(size_t)atoll(tok[2].c_str());
            // Optional match=<value>: rows whose LIVE value still equals the
            // searched/refined value come first (stable), unreadable rows
            // (address unmapped since the scan) go last, and the header
            // reports "OK <total> <matching> <unreadable>". Without this,
            // transient hits that already changed bury the real target.
            bool hasMatch=false; uint64_t matchRaw=0; bool fast=false;
            for (auto& t : tok) {
                if (t.rfind("match=",0)==0 && g_type!=T_BYTES) {
                    bool pok; matchRaw=parseRaw(g_type,t.substr(6),pok); hasMatch=pok;
                } else if (t=="fast=1") fast=true;
            }
            int sz = g_type==T_BYTES ? std::max(1,g_bytesLen) : typeSize(g_type);
            // Window-cached live reads (hits are ascending) so ordering
            // stays fast even with millions of candidates.
            const size_t kWin = 256u<<10;
            std::vector<uint8_t> win(kWin);
            uint64_t winStart = ~0ULL; size_t winLen = 0;
            auto readHit=[&](const Hit& h, uint8_t* buf)->bool{
                if (sz>64) return false;
                if (h.addr>=winStart && h.addr+sz<=winStart+winLen) {
                    memcpy(buf, win.data()+(h.addr-winStart), sz);
                    return true;
                }
                uint64_t base = h.addr & ~0xFFFULL;
                if (readMem(g_pid, base, win.data(), kWin)) {
                    winStart=base; winLen=kWin;
                    memcpy(buf, win.data()+(h.addr-winStart), sz);
                    return true;
                }
                return readMem(g_pid,h.addr,buf,sz);
            };
            auto formatHit=[&](const Hit& h)->std::string{
                // Direct small read: displayed rows are match-ordered, not
                // ascending, so the 256KB window cache would thrash here.
                uint8_t buf[64]={0};
                if (sz>64 || !readMem(g_pid,h.addr,buf,sz)) return "unreadable";
                if (g_type==T_BYTES) { std::string val; char hx[3];
                    for(int j=0;j<sz;j++){snprintf(hx,sizeof hx,"%02x",buf[j]);val+=hx;}
                    return val;
                }
                uint64_t plain = loadRaw(buf,g_type) ^ (g_xor ? h.aux : 0);
                return formatRaw(g_type,plain);
            };
            // fast=1 (the periodic live refresh): reuse the ordering and
            // counts from the last full results call and re-read only the
            // displayed window, instead of live-reading and re-sorting up
            // to millions of hits every refresh tick.
            bool cacheValid = g_cacheVersion==g_hitsVersion &&
                              g_cacheHasMatch==hasMatch &&
                              (!hasMatch || g_cacheMatchRaw==matchRaw) &&
                              g_cacheOrder.size()==g_hits.size();
            size_t matchCount, unreadable;
            std::vector<size_t> order;
            std::vector<std::string> windowVals;
            if (fast && cacheValid) {
                order=g_cacheOrder;
                matchCount=g_cacheMatchCount; unreadable=g_cacheUnreadable;
            } else {
                struct Row { size_t idx; int tier; };
                std::vector<Row> rows; rows.reserve(g_hits.size());
                matchCount=0; unreadable=0;
                for (size_t i=0;i<g_hits.size();i++) {
                    const Hit& h=g_hits[i];
                    uint8_t buf[64]={0};
                    if (!readHit(h,buf)) {
                        unreadable++;
                        rows.push_back({i,2});
                        continue;
                    }
                    bool isMatch=false;
                    if (g_type!=T_BYTES && hasMatch) {
                        uint64_t plain = loadRaw(buf,g_type) ^ (g_xor ? h.aux : 0);
                        isMatch = plain==matchRaw;
                    }
                    if (isMatch) matchCount++;
                    rows.push_back({i,isMatch?0:1});
                }
                std::stable_sort(rows.begin(),rows.end(),
                    [](const Row& a,const Row& b){ return a.tier<b.tier; });
                order.reserve(rows.size());
                for (auto& r:rows) order.push_back(r.idx);
                g_cacheVersion=g_hitsVersion; g_cacheHasMatch=hasMatch;
                g_cacheMatchRaw=matchRaw; g_cacheOrder=order;
                g_cacheMatchCount=matchCount; g_cacheUnreadable=unreadable;
            }
            auto maps=readMaps(g_pid);
            ok(std::to_string(g_hits.size()) + " " + std::to_string(matchCount) +
               " " + std::to_string(unreadable));
            for (size_t n=off;n<order.size() && n<off+lim;n++) {
                const Hit& h=g_hits[order[n]];
                printf("%llx\t%s\t%s\t%llx\t%s\n",(unsigned long long)h.addr,
                       formatHit(h).c_str(),
                       regionNameFor(h.addr,maps).c_str(),
                       (unsigned long long)h.aux,
                       moduleRefFor(h.addr,maps).c_str());
            }
        }
        else if (cmd=="read" && tok.size()>=3) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            uint8_t buf[8];
            if (readMem(g_pid,addr,buf,typeSize(t))) ok(formatRaw(t,loadRaw(buf,t)));
            else err("read failed");
        }
        else if (cmd=="dump" && tok.size()>=3) {
            // Hex dump for the hex view: OK <addr> then 32 bytes per line.
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            long want=atol(tok[2].c_str());
            if (want<16) want=16; if (want>4096) want=4096;
            std::vector<uint8_t> buf((size_t)want);
            if (!readMem(g_pid,addr,buf.data(),buf.size())) { err("read failed"); endResp(); continue; }
            char hdr[32]; snprintf(hdr,sizeof hdr,"%llx",(unsigned long long)addr);
            ok(hdr);
            for (long i=0;i<want;i+=32) {
                std::string l; char hx[4];
                for (long j=i;j<std::min(want,i+32);j++) {
                    snprintf(hx,sizeof hx,"%02x",buf[(size_t)j]); l+=hx;
                }
                printf("%s\n",l.c_str());
            }
        }
        else if (cmd=="modref" && tok.size()>=2) {
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            std::string ref=moduleRefFor(addr,readMaps(g_pid));
            ok(ref.empty()?"-":ref);
        }
        else if (cmd=="resolve" && tok.size()>=3) {
            // resolve <fileOffsetHex> <path...>  (path may contain spaces)
            uint64_t fileOff=strtoull(tok[1].c_str(),nullptr,0);
            size_t p1=line.find(tok[1]);
            std::string path=trim(line.substr(p1+tok[1].size()));
            uint64_t addr=0;
            if (resolveModuleRef(path,fileOff,addr)) {
                char buf[32]; snprintf(buf,sizeof buf,"%llx",(unsigned long long)addr);
                ok(buf);
            } else err("module not mapped");
        }
        else if (cmd=="write" && tok.size()>=4) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            bool pok; uint64_t raw=parseRaw(t,tok[3],pok);
            if(!pok){err("bad value");endResp();continue;}
            if (tok.size()>=5) raw ^= strtoull(tok[4].c_str(),nullptr,0);
            if (writeMem(g_pid,addr,&raw,typeSize(t))) ok("written");
            else err("write failed");
        }
        else if (cmd=="freeze" && tok.size()>=4) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            bool pok; uint64_t raw=parseRaw(t,tok[3],pok);
            if(!pok){err("bad value");endResp();continue;}
            if (tok.size()>=5) raw ^= strtoull(tok[4].c_str(),nullptr,0);
            { std::lock_guard<std::mutex> lk(g_frozenMu);
              g_frozen[{g_pid,addr}]={t,raw,g_pidStart}; }
            writeMem(g_pid,addr,&raw,typeSize(t));
            ok("frozen");
        }
        else if (cmd=="unfreeze" && tok.size()>=2) {
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            std::lock_guard<std::mutex> lk(g_frozenMu);
            for (auto it=g_frozen.begin();it!=g_frozen.end();)
                it = it->first.second==addr ? g_frozen.erase(it) : std::next(it);
            ok("unfrozen");
        }
        else if (cmd=="freezeinterval" && tok.size()>=2) {
            int ms=atoi(tok[1].c_str());
            if (ms<20) ms=20; if (ms>1000) ms=1000;
            g_freezeMs=ms; ok(std::to_string(ms));
        }
        else if (cmd=="freezelist") {
            std::lock_guard<std::mutex> lk(g_frozenMu);
            ok(std::to_string(g_frozen.size()));
            for (auto&kv:g_frozen)
                printf("%llx\t%d\t%s\n",(unsigned long long)kv.first.second,
                       kv.first.first,typeName(kv.second.type));
        }
        else if (cmd=="pointer" && tok.size()>=3) {
            uint64_t target=strtoull(tok[1].c_str(),nullptr,0);
            const std::string& cat=tok[2];
            std::vector<Hit> saved=g_hits; g_hits.clear(); g_truncated=false;
            size_t savedCap=g_cap; g_cap=100000;
            scanRegions(cat,true,8,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                for (size_t i=0;i+8<=total && i<mainLen;i+=8) {
                    uint64_t v; memcpy(&v,buf+i,8);
                    if (v<=target && target-v<=0x1000) {
                        out.push_back({base+i,target-v});
                        if(hitCount.fetch_add(1)+1>=g_cap) return;
                    }
                }});
            g_cap=savedCap;
            ok(std::to_string(g_hits.size())+(cancelled()?" cancelled":""));
            auto maps=readMaps(g_pid);
            for (size_t i=0;i<g_hits.size() && i<500;i++)
                printf("%llx\t+%llx\t%s\t%s\n",(unsigned long long)g_hits[i].addr,
                    (unsigned long long)g_hits[i].raw,
                    regionNameFor(g_hits[i].addr,maps).c_str(),
                    moduleRefFor(g_hits[i].addr,maps).c_str());
            g_hits=saved; g_hitsVersion++;
        }
        else if (cmd=="ptrchain" && tok.size()>=4) {
            // Multi-level pointer scan: ptrchain 0xADDR <cat> <depth 2..4> [maxOffHex]
            // Reverse BFS: each level scans for slots pointing within maxOff
            // below any node of the previous level. Output rows:
            // addr \t off1,off2,... \t region \t moduleRef
            // where walking moduleRef -> +off1 -> deref -> +off2 ... lands
            // on the target. Module-backed chains sort first (they survive
            // ASLR); heap-only chains follow.
            uint64_t target=strtoull(tok[1].c_str(),nullptr,0);
            const std::string& cat=tok[2];
            int depth=atoi(tok[3].c_str()); if(depth<2)depth=2; if(depth>4)depth=4;
            uint64_t maxOff=tok.size()>=5?strtoull(tok[4].c_str(),nullptr,0):0x1000;
            struct Node{uint64_t addr; std::vector<uint64_t> offs;};
            std::vector<Node> level{{target,{}}};
            std::vector<Hit> saved=g_hits;
            size_t savedCap=g_cap;
            for(int d=0;d<depth && !level.empty() && !cancelled();d++){
                std::vector<uint64_t> targets;
                for(auto&n:level) targets.push_back(n.addr);
                std::sort(targets.begin(),targets.end());
                g_hits.clear(); g_truncated=false; g_cap=200000;
                scanRegions(cat,true,8,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen,std::vector<Hit>& out,std::atomic<size_t>& hitCount){
                    for(size_t i=0;i+8<=total && i<mainLen;i+=8){
                        uint64_t v; memcpy(&v,buf+i,8);
                        auto it=std::lower_bound(targets.begin(),targets.end(),v);
                        if(it!=targets.end() && *it-v<=maxOff){
                            out.push_back({base+i,*it-v,(uint64_t)(it-targets.begin())});
                            if(hitCount.fetch_add(1)+1>=g_cap) return;
                        }
                    }});
                // Map target addr -> its chain (first wins).
                std::map<uint64_t,std::vector<uint64_t>> chainOf;
                for(auto&n:level) if(!chainOf.count(n.addr)) chainOf[n.addr]=n.offs;
                std::vector<Node> next;
                std::map<uint64_t,bool> seen;
                for(auto&h:g_hits){
                    if(seen[h.addr]) continue; seen[h.addr]=true;
                    uint64_t taddr=targets[(size_t)h.aux];
                    Node nd; nd.addr=h.addr; nd.offs.push_back(h.raw);
                    auto& rest=chainOf[taddr];
                    nd.offs.insert(nd.offs.end(),rest.begin(),rest.end());
                    next.push_back(nd);
                    if(next.size()>=20000) break;
                }
                level=next;
            }
            g_cap=savedCap; g_hits=saved; g_hitsVersion++;
            auto maps=readMaps(g_pid);
            std::stable_sort(level.begin(),level.end(),[&](const Node&a,const Node&b){
                bool am=!moduleRefFor(a.addr,maps).empty();
                bool bm=!moduleRefFor(b.addr,maps).empty();
                return am>bm;
            });
            ok(std::to_string(level.size())+(cancelled()?" cancelled":""));
            for(size_t i=0;i<level.size() && i<500;i++){
                std::string offs;
                for(size_t j=0;j<level[i].offs.size();j++){
                    if(j) offs+=",";
                    char b[24]; snprintf(b,sizeof b,"%llx",(unsigned long long)level[i].offs[j]); offs+=b;
                }
                printf("%llx\t%s\t%s\t%s\n",(unsigned long long)level[i].addr,
                    offs.c_str(),regionNameFor(level[i].addr,maps).c_str(),
                    moduleRefFor(level[i].addr,maps).c_str());
            }
        }
        else if ((cmd=="writeall"||cmd=="freezeall") && tok.size()>=3) {
            // Batch write/freeze every current hit (XOR keys honored).
            Type t; if(!parseType(tok[1],t)){err("bad type");endResp();continue;}
            if(!targetAlive()){err("target process changed — reattach");endResp();continue;}
            // Freezing is a per-address loop in the helper: freezing a
            // million-hit result set would hammer the target and lock
            // the freeze thread. Refine first.
            if(cmd=="freezeall" && g_hits.size()>10000){
                err("too many results to freeze ("+std::to_string(g_hits.size())+
                    ", max 10000) — refine first");
                endResp();continue;
            }
            bool pok; uint64_t plain=parseRaw(t,tok[2],pok);
            if(!pok){err("bad value");endResp();continue;}
            int sz=typeSize(t); size_t done=0;
            for(auto&h:g_hits){
                uint64_t raw=plain^(g_xor?h.aux:0);
                uint8_t buf[8]; memcpy(buf,&raw,8);
                if(cmd=="freezeall"){
                    uint8_t probe[8];
                    if(readMem(g_pid,h.addr,probe,sz)){
                        std::lock_guard<std::mutex> lk(g_frozenMu);
                        g_frozen[{g_pid,h.addr}]={t,raw,g_pidStart};
                        done++;
                    }
                } else if(writeMem(g_pid,h.addr,buf,sz)) done++;
                if((done&0x3FFF)==0 && cancelled()) break;
            }
            ok(std::to_string(done));
        }
        else if (cmd=="timescale" && tok.size()>=2) {
            char* end = nullptr;
            double sc = strtod(tok[1].c_str(), &end);
            if (end == tok[1].c_str()) err("bad scale");
            else {
                std::string info, emsg;
                if (applyTimeScale(sc, info, emsg)) ok(info);
                else err(emsg);
            }
        }
        else if (cmd=="timescalestatus") {
            bool active = targetAlive() && findModuleBase(g_pid, "libnexscope_speed.so") != 0;
            uint32_t hooks = (active && g_tsCtl) ? g_tsCtl->hooks.load(std::memory_order_acquire) : 0;
            char buf[64];
            snprintf(buf, sizeof(buf), "%d %.1f %u", active ? 1 : 0, active ? g_tsScale : 1.0, hooks);
            ok(buf);
        }
        else if (cmd=="watch" && tok.size()>=2) {
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t targetAddr = strtoull(tok[1].c_str(), nullptr, 0);
            int sec = tok.size() >= 3 ? atoi(tok[2].c_str()) : 8;
            std::string emsg;
            auto whits = runHardwareWatch(targetAddr, sec, emsg);
            if (!emsg.empty()) { err(emsg); endResp(); continue; }
            auto maps = readMaps(g_pid);
            ok(std::to_string(whits.size()));
            for (auto& wh : whits) {
                std::string mref = moduleRefFor(wh.pc, maps);
                if (mref.empty()) mref = "unknown";
                printf("%llx %08x %s %llx %llx %llx %u\n",
                    (unsigned long long)wh.pc, wh.insn, mref.c_str(),
                    (unsigned long long)wh.x0, (unsigned long long)wh.x1,
                    (unsigned long long)wh.x8, wh.count);
            }
        }
        else if (cmd=="codepatch" && tok.size()>=3) {
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr = strtoull(tok[1].c_str(), nullptr, 0);
            std::vector<uint8_t> patchBytes;
            if (!parseHexBytes(tok[2], patchBytes) || patchBytes.size() > 64) {
                err("bad hex bytes"); endResp(); continue;
            }
            auto key = std::make_pair(g_pid, addr);
            if (g_codePatches.find(key) == g_codePatches.end()) {
                std::vector<uint8_t> orig(patchBytes.size());
                if (!readMem(g_pid, addr, orig.data(), orig.size())) {
                    err("cannot read code address"); endResp(); continue;
                }
                g_codePatches[key] = std::move(orig);
            }
            if (writeMem(g_pid, addr, patchBytes.data(), patchBytes.size())) {
                ok("patched " + toHexBytes(g_codePatches[key]) + " -> " + toHexBytes(patchBytes));
            } else {
                err("code write failed");
            }
        }
        else if (cmd=="coderestore" && tok.size()>=2) {
            if (!targetAlive()) { err("target process changed — reattach"); endResp(); continue; }
            uint64_t addr = strtoull(tok[1].c_str(), nullptr, 0);
            auto key = std::make_pair(g_pid, addr);
            auto it = g_codePatches.find(key);
            if (it == g_codePatches.end()) { err("not patched"); endResp(); continue; }
            if (writeMem(g_pid, addr, it->second.data(), it->second.size())) {
                std::string origHex = toHexBytes(it->second);
                g_codePatches.erase(it);
                ok("restored " + origHex);
            } else {
                err("code restore failed");
            }
        }
        else if (cmd=="codelist") {
            ok(std::to_string(g_codePatches.size()));
            for (auto& kv : g_codePatches) {
                if (kv.first.first == g_pid) {
                    printf("%llx %s\n", (unsigned long long)kv.first.second, toHexBytes(kv.second).c_str());
                }
            }
        }
        else err("unknown command");
        endResp();
    }
    clearSnapshot();
    closeTimeScaleCtl();
    g_run=false;
    freezer.join();
    return 0;
}
