// NexScope root helper — original implementation.
// Line protocol on stdin/stdout. Every response ends with a line "END".
// First response line is "OK ..." or "ERR ...".
#include <algorithm>
#include <atomic>
#include <cerrno>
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
#include <sys/uio.h>
#include <sys/utsname.h>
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

// ---------- memory IO ----------
static int g_pid = -1;
static int g_memFd = -1;
static void closeMem() { if (g_memFd>=0) { close(g_memFd); g_memFd=-1; } }
static bool readMem(int pid, uint64_t addr, void* buf, size_t len) {
    struct iovec local{buf,len};
    struct iovec remote{(void*)(uintptr_t)addr,len};
    ssize_t n = process_vm_readv(pid,&local,1,&remote,1,0);
    if (n==(ssize_t)len) return true;
    if (pid==g_pid) {
        if (g_memFd<0) { char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid); g_memFd=open(path,O_RDWR); }
        if (g_memFd>=0 && pread(g_memFd,buf,len,(off_t)addr)==(ssize_t)len) return true;
    } else {
        char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid);
        int fd=open(path,O_RDONLY);
        if (fd>=0) { bool ok=pread(fd,buf,len,(off_t)addr)==(ssize_t)len; close(fd); if(ok) return true; }
    }
    return false;
}
static bool writeMem(int pid, uint64_t addr, const void* buf, size_t len) {
    struct iovec local{(void*)buf,len};
    struct iovec remote{(void*)(uintptr_t)addr,len};
    ssize_t n = process_vm_writev(pid,&local,1,&remote,1,0);
    if (n==(ssize_t)len) return true;
    if (pid==g_pid) {
        if (g_memFd<0) { char path[64]; snprintf(path,sizeof path,"/proc/%d/mem",pid); g_memFd=open(path,O_RDWR); }
        if (g_memFd>=0 && pwrite(g_memFd,buf,len,(off_t)addr)==(ssize_t)len) return true;
    }
    return false;
}

// ---------- maps / regions ----------
struct Region { uint64_t start,end; char perms[5]; std::string path; };
static std::vector<Region> readMaps(int pid) {
    std::vector<Region> out;
    char path[64]; snprintf(path,sizeof path,"/proc/%d/maps",pid);
    FILE* f=fopen(path,"r"); if(!f) return out;
    char line[1024];
    while (fgets(line,sizeof line,f)) {
        Region r; unsigned long long s,e,off; char perms[8]={0}; char pth[768]={0};
        int n=sscanf(line,"%llx-%llx %7s %llx %*s %*s %767[^\n]",&s,&e,perms,&off,pth);
        if (n<3) continue;
        r.start=s; r.end=e; memcpy(r.perms,perms,4); r.perms[4]=0;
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
    if (cat=="all") return r.perms[1]=='w';
    if (cat=="anon") return anon;
    if (cat=="heap") return anon || r.path=="[heap]";
    if (cat=="libs") return r.path.find(".so")!=std::string::npos;
    if (cat=="stack") return r.path.rfind("[stack",0)==0;
    if (cat=="code") return r.perms[2]=='x';
    return false;
}
static std::string regionNameFor(uint64_t addr, const std::vector<Region>& maps) {
    for (auto& r: maps) if (addr>=r.start && addr<r.end)
        return r.path.empty() ? std::string("[anon]") : r.path;
    return "?";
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

struct Frozen { int pid; Type type; uint64_t raw; };
static std::map<uint64_t,Frozen> g_frozen;
static std::mutex g_frozenMu;
static std::atomic<bool> g_run{true};
static void freezeLoop() {
    while (g_run) {
        { std::lock_guard<std::mutex> lk(g_frozenMu);
          for (auto it = g_frozen.begin(); it != g_frozen.end(); ) {
              // Auto-stop when the target died or the address went
              // unreadable: hammering a dead/recycled address corrupts
              // whatever now lives there.
              uint8_t probe[8];
              bool alive = kill(it->second.pid, 0) == 0;
              if (!alive || !readMem(it->second.pid, it->first, probe,
                                     typeSize(it->second.type))) {
                  it = g_frozen.erase(it);
                  continue;
              }
              uint64_t raw=it->second.raw;
              writeMem(it->second.pid, it->first, &raw, typeSize(it->second.type));
              ++it;
          } }
        usleep(g_freezeMs.load()*1000);
    }
}

// Iterate readable chunks of matching regions; cb(base, buf, len) with overlap handled by caller margin.
template <typename F>
static void scanRegions(const std::string& cat, bool needWrite, size_t overlap, F&& cb) {
    auto maps = readMaps(g_pid);
    std::vector<uint8_t> buf(kChunk + overlap);
    for (auto& r : maps) {
        if (!regionMatch(r,cat,needWrite)) continue;
        uint64_t addr = r.start;
        while (addr < r.end) {
            size_t want = (size_t)std::min<uint64_t>(kChunk, r.end-addr);
            size_t total = want;
            if (addr+want < r.end) total = std::min<size_t>(want+overlap, (size_t)(r.end-addr));
            if (readMem(g_pid, addr, buf.data(), total)) cb(addr, buf.data(), total, want);
            addr += want;
            if (g_hits.size()>=g_cap) { g_truncated=true; return; }
        }
    }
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

int main() {
    setvbuf(stdout,nullptr,_IOLBF,0);
    std::thread freezer(freezeLoop);
    std::string line;
    char* rawLine=nullptr; size_t cap=0; ssize_t len;
    while ((len=getline(&rawLine,&cap,stdin))>=0) {
        line = trim(std::string(rawLine, (size_t)len));
        if (line.empty()) continue;
        auto tok = split(line);
        const std::string& cmd = tok[0];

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
            else { closeMem(); g_pid=pid; g_hits.clear(); ok(std::to_string(pid)+" "+name); }
        }
        else if (g_pid<0 && cmd!="ping" && cmd!="list" && cmd!="sysinfo") err("not attached");
        else if (cmd=="maps") {
            auto maps=readMaps(g_pid); ok(std::to_string(maps.size()));
            for (auto&r:maps) printf("%llx-%llx\t%s\t%s\n",(unsigned long long)r.start,
                (unsigned long long)r.end,r.perms,r.path.c_str());
        }
        else if (cmd=="scan" && tok.size()>=4) {
            Type t; if(!parseType(tok[1],t)) { err("bad type"); endResp(); continue; }
            g_type=t; g_bytesLen=0; g_hits.clear(); g_truncated=false; g_xor=false;
            const std::string& cat=tok[2]; const std::string& mode=tok[3];
            int sz=typeSize(t);
            int step=scanStep(sz,tok);
            auto valAt=[&](const uint8_t* buf,size_t i){ return loadRaw(buf+i,t); };
            if (mode=="exact" && tok.size()>=5) {
                bool pok; uint64_t want=parseRaw(t,tok[4],pok);
                if(!pok){err("bad value");endResp();continue;}
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)==want) { g_hits.push_back({base+i,want,0});
                            if(g_hits.size()>=g_cap) return; }
                    }});
            } else if (mode=="unknown") {
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        g_hits.push_back({base+i,valAt(buf,i),0});
                        if(g_hits.size()>=g_cap) return;
                    }});
            } else if (mode=="range" && tok.size()>=6) {
                bool p1,p2; uint64_t loR=parseRaw(t,tok[4],p1), hiR=parseRaw(t,tok[5],p2);
                if(!p1||!p2){err("bad range");endResp();continue;}
                double lo=rawAsDouble(t,loR), hi=rawAsDouble(t,hiR);
                if (lo>hi) std::swap(lo,hi);
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t raw=valAt(buf,i); double v=rawAsDouble(t,raw);
                        if (v>=lo && v<=hi) { g_hits.push_back({base+i,raw,0});
                            if(g_hits.size()>=g_cap) return; }
                    }});
            } else if (mode=="fuzzy" && tok.size()>=6) {
                bool pok; uint64_t wantR=parseRaw(t,tok[4],pok);
                double tol=strtod(tok[5].c_str(),nullptr);
                if(!pok||tol<0){err("bad fuzzy");endResp();continue;}
                double want=rawAsDouble(t,wantR);
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t raw=valAt(buf,i); double v=rawAsDouble(t,raw);
                        if (std::isfinite(v) && std::fabs(v-want)<=tol) {
                            g_hits.push_back({base+i,raw,0});
                            if(g_hits.size()>=g_cap) return; }
                    }});
            } else if (mode=="xor" && tok.size()>=6) {
                // Stored = plain XOR key (key supplied, decimal or 0x hex).
                bool pok; uint64_t plain=parseRaw(t,tok[4],pok);
                uint64_t key=strtoull(tok[5].c_str(),nullptr,0);
                if(!pok){err("bad value");endResp();continue;}
                uint64_t mask = sz==8 ? ~0ULL : ((1ULL<<(sz*8))-1);
                key &= mask; uint64_t stored=(plain^key)&mask;
                g_xor=true;
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)==stored) { g_hits.push_back({base+i,stored,key});
                            if(g_hits.size()>=g_cap) return; }
                    }});
            } else if (mode=="xorauto" && tok.size()>=5) {
                // Differential encrypted search: every slot is a candidate whose
                // key is derived as stored^plain. A later refine-exact with the
                // new plain value keeps only slots whose stored value matches
                // newPlain^key, which isolates the real encrypted value.
                bool pok; uint64_t plain=parseRaw(t,tok[4],pok);
                if(!pok){err("bad value");endResp();continue;}
                g_xor=true;
                scanRegions(cat,true,sz,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        uint64_t stored=valAt(buf,i);
                        g_hits.push_back({base+i,stored,stored^plain});
                        if(g_hits.size()>=g_cap) return;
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
                scanRegions(cat,true,window,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                    for (size_t i=0;i+sz<=total && i<mainLen;i+=step) {
                        if (valAt(buf,i)!=vals[0]) continue;
                        bool all=true;
                        for (size_t v=1;v<vals.size()&&all;v++) {
                            bool found=false;
                            for (size_t j=i;j+sz<=total && j<i+window;j+=sz)
                                if (valAt(buf,j)==vals[v]) { found=true; break; }
                            all=found;
                        }
                        if (all) { g_hits.push_back({base+i,vals[0],0});
                            if(g_hits.size()>=g_cap) return; }
                    }});
            } else { err("bad scan mode"); endResp(); continue; }
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":""));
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
            g_type=T_BYTES; g_bytesLen=(int)pat.size(); g_hits.clear(); g_truncated=false; g_xor=false; scanStep(1,tok);
            scanRegions(cat,false,pat.size(),[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                for (size_t i=0;i+pat.size()<=total && i<mainLen;i++) {
                    bool m=true;
                    for (size_t j=0;j<pat.size();j++) if (pat[j]>=0 && buf[i+j]!=(uint8_t)pat[j]) { m=false; break; }
                    if (m) { uint64_t raw=0; memcpy(&raw,buf+i,std::min<size_t>(pat.size(),8));
                        g_hits.push_back({base+i,raw});
                        if(g_hits.size()>=g_cap) return; }
                }});
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":""));
        }
        else if (cmd=="text" && tok.size()>=4) {
            const std::string& cat=tok[1]; bool utf16 = tok[2]=="utf16";
            size_t p1=line.find(tok[2]); std::string text=trim(line.substr(p1+tok[2].size()));
            std::vector<uint8_t> pat;
            for (char c: text) { pat.push_back((uint8_t)c); if(utf16) pat.push_back(0); }
            if (pat.empty()) { err("empty text"); endResp(); continue; }
            g_type=T_BYTES; g_bytesLen=(int)pat.size(); g_hits.clear(); g_truncated=false; g_xor=false; scanStep(1,tok);
            scanRegions(cat,false,pat.size(),[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                for (size_t i=0;i+pat.size()<=total && i<mainLen;i++) {
                    if (memcmp(buf+i,pat.data(),pat.size())==0) {
                        g_hits.push_back({base+i,0});
                        if(g_hits.size()>=g_cap) return; }
                }});
            ok(std::to_string(g_hits.size())+(g_truncated?" truncated":""));
        }
        else if (cmd=="refine" && tok.size()>=2) {
            const std::string& mode=tok[1];
            bool pok=true; uint64_t want=0;
            if (tok.size()>=3) want=parseRaw(g_type,tok[2],pok);
            if ((mode=="exact"||mode=="greater"||mode=="less"||mode=="fuzzy"||mode=="range") && !pok) { err("bad value"); endResp(); continue; }
            std::vector<Hit> next; next.reserve(g_hits.size());
            int sz = g_type==T_BYTES ? std::max(1,g_bytesLen) : typeSize(g_type);
            // Window-cached reads: hits are ascending, so one 256KB read serves
            // many hits instead of a syscall per hit (matters at millions).
            const size_t kWin = 256u<<10;
            std::vector<uint8_t> win(kWin);
            uint64_t winStart = ~0ULL; size_t winLen = 0;
            for (auto& h : g_hits) {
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
            g_hits.swap(next);
            ok(std::to_string(g_hits.size()));
        }
        else if (cmd=="count") ok(std::to_string(g_hits.size()));
        else if (cmd=="results" && tok.size()>=3) {
            size_t off=(size_t)atoll(tok[1].c_str()), lim=(size_t)atoll(tok[2].c_str());
            // Optional match=<value>: rows whose LIVE value still equals the
            // searched/refined value come first (stable), unreadable rows
            // (address unmapped since the scan) go last, and the header
            // reports "OK <total> <matching> <unreadable>". Without this,
            // transient hits that already changed bury the real target.
            bool hasMatch=false; uint64_t matchRaw=0;
            for (auto& t : tok) if (t.rfind("match=",0)==0 && g_type!=T_BYTES) {
                bool pok; matchRaw=parseRaw(g_type,t.substr(6),pok); hasMatch=pok;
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
            struct Row { size_t idx; int tier; std::string val; };
            std::vector<Row> rows; rows.reserve(g_hits.size());
            size_t matchCount=0, unreadable=0;
            for (size_t i=0;i<g_hits.size();i++) {
                const Hit& h=g_hits[i];
                uint8_t buf[64]={0};
                if (!readHit(h,buf)) {
                    unreadable++;
                    rows.push_back({i,2,"unreadable"});
                    continue;
                }
                std::string val;
                bool isMatch=false;
                if (g_type==T_BYTES) { char hx[3];
                    for(int j=0;j<sz;j++){snprintf(hx,sizeof hx,"%02x",buf[j]);val+=hx;}
                } else {
                    uint64_t plain = loadRaw(buf,g_type) ^ (g_xor ? h.aux : 0);
                    val = formatRaw(g_type,plain);
                    isMatch = hasMatch && plain==matchRaw;
                }
                if (isMatch) matchCount++;
                rows.push_back({i,isMatch?0:1,val});
            }
            std::stable_sort(rows.begin(),rows.end(),
                [](const Row& a,const Row& b){ return a.tier<b.tier; });
            auto maps=readMaps(g_pid);
            ok(std::to_string(g_hits.size()) + " " + std::to_string(matchCount) +
               " " + std::to_string(unreadable));
            for (size_t n=off;n<rows.size() && n<off+lim;n++) {
                const Hit& h=g_hits[rows[n].idx];
                printf("%llx\t%s\t%s\t%llx\n",(unsigned long long)h.addr,rows[n].val.c_str(),
                       regionNameFor(h.addr,maps).c_str(),
                       (unsigned long long)h.aux);
            }
        }
        else if (cmd=="read" && tok.size()>=3) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            uint8_t buf[8];
            if (readMem(g_pid,addr,buf,typeSize(t))) ok(formatRaw(t,loadRaw(buf,t)));
            else err("read failed");
        }
        else if (cmd=="write" && tok.size()>=4) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            bool pok; uint64_t raw=parseRaw(t,tok[3],pok);
            if(!pok){err("bad value");endResp();continue;}
            if (tok.size()>=5) raw ^= strtoull(tok[4].c_str(),nullptr,0);
            if (writeMem(g_pid,addr,&raw,typeSize(t))) ok("written");
            else err("write failed");
        }
        else if (cmd=="freeze" && tok.size()>=4) {
            Type t; if(!parseType(tok[2],t)){err("bad type");endResp();continue;}
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            bool pok; uint64_t raw=parseRaw(t,tok[3],pok);
            if(!pok){err("bad value");endResp();continue;}
            if (tok.size()>=5) raw ^= strtoull(tok[4].c_str(),nullptr,0);
            { std::lock_guard<std::mutex> lk(g_frozenMu); g_frozen[addr]={g_pid,t,raw}; }
            writeMem(g_pid,addr,&raw,typeSize(t));
            ok("frozen");
        }
        else if (cmd=="unfreeze" && tok.size()>=2) {
            uint64_t addr=strtoull(tok[1].c_str(),nullptr,0);
            std::lock_guard<std::mutex> lk(g_frozenMu); g_frozen.erase(addr);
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
            for (auto&kv:g_frozen) printf("%llx\t%d\n",(unsigned long long)kv.first,kv.second.pid);
        }
        else if (cmd=="pointer" && tok.size()>=3) {
            uint64_t target=strtoull(tok[1].c_str(),nullptr,0);
            const std::string& cat=tok[2];
            std::vector<Hit> saved=g_hits; g_hits.clear(); g_truncated=false;
            scanRegions(cat,true,8,[&](uint64_t base,const uint8_t* buf,size_t total,size_t mainLen){
                for (size_t i=0;i+8<=total && i<mainLen;i+=8) {
                    uint64_t v; memcpy(&v,buf+i,8);
                    if (v<=target && target-v<=0x1000) {
                        g_hits.push_back({base+i,target-v});
                        if(g_hits.size()>=100000) return;
                    }
                }});
            ok(std::to_string(g_hits.size()));
            auto maps=readMaps(g_pid);
            for (size_t i=0;i<g_hits.size() && i<500;i++)
                printf("%llx\t+%llx\t%s\n",(unsigned long long)g_hits[i].addr,
                    (unsigned long long)g_hits[i].raw,regionNameFor(g_hits[i].addr,maps).c_str());
            g_hits=saved;
        }
        else err("unknown command");
        endResp();
    }
    g_run=false;
    freezer.join();
    return 0;
}
