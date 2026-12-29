#!/usr/bin/env python3
import subprocess, sys, time, os
BASE=os.path.dirname(os.path.abspath(__file__)); H=os.path.join(BASE,"helper_host")
D=os.path.join(BASE,"dummy")
FIFO="/tmp/nexmem_dummy_fifo"; INFO="/tmp/nexmem_dummy_info"
for f in (FIFO,INFO):
    try: os.unlink(f)
    except FileNotFoundError: pass
helper = subprocess.Popen([os.path.join(BASE,"wrapper"),FIFO,INFO,D,H],
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
for _ in range(100):
    if os.path.exists(INFO) and os.path.getsize(INFO)>0: break
    time.sleep(0.05)
info = open(INFO).readline().strip()
class Dummy:
    def __init__(self): self.f=open(FIFO,"w")
    @property
    def stdin(self): return self
    def write(self,s): self.f.write(s)
    def flush(self): self.f.flush()
dummy = Dummy()
print("dummy:", info)
kv = dict(p.split("=", 1) for p in info.split())
pid = kv["pid"]; coins = kv["coins"]; heap10 = kv["heap10"]; vault = kv["vault"]
moves = kv["moves"]; decoys = kv["decoys"]; big = kv["big"]
moves64 = kv["moves64"]; decoys64 = kv["decoys64"]; ptr2 = kv["ptr2"]
def dummy_cmd(s):
    dummy.stdin.write(s + "\n"); dummy.stdin.flush(); time.sleep(0.1)
def result_rows(extra=""):
    return [l.split("\t") for l in cmd(f"results 0 500 {extra}".strip())[1:]]
def cmd(c):
    helper.stdin.write(c + "\n"); helper.stdin.flush()
    lines = []
    while True:
        l = helper.stdout.readline().rstrip("\n")
        if l == "END": break
        lines.append(l)
    print(">", c, "=>", lines[:6], "..." if len(lines) > 6 else "")
    return lines
fails = []
def check(name, cond):
    print(("PASS" if cond else "FAIL"), name)
    if not cond: fails.append(name)

check("ping", cmd("ping")[0].startswith("OK pong"))
# sysinfo: key=value shape, graceful unknowns on host (no /data/adb, maybe no selinuxfs)
r = cmd("sysinfo")
kv = dict(l.split("=", 1) for l in r[1:] if "=" in l)
check("sysinfo shape", r[0] == "OK sysinfo" and
      {"uid", "selinux", "rootmanager", "kernel"} <= set(kv))
check("sysinfo values valid", kv.get("selinux") in ("enforcing", "permissive", "unknown") and
      kv.get("rootmanager") in ("KernelSU", "APatch", "Magisk", "unknown") and
      kv.get("kernel") not in (None, "", "unknown"))
check("sysinfo uid matches helper uid", kv.get("uid") == str(os.getuid()))
check("list has dummy", any(l.split("\t")[0] == pid for l in cmd("list")[1:]))
check("attach", cmd(f"attach {pid}")[0].startswith("OK"))
r = cmd("scan i32 all exact 1234567")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("exact scan finds coins+heap", coins[2:] in addrs and heap10[2:] in addrs)
check("read coins", cmd(f"read {coins} i32")[0] == "OK 1234567")
check("write coins", cmd(f"write {coins} i32 555000")[0].startswith("OK"))
check("read back written", cmd(f"read {coins} i32")[0] == "OK 555000")
# unknown + refine
cmd("scan i32 all unknown")
dummy.stdin.write("set 555001\n"); dummy.stdin.flush(); time.sleep(0.1)
r = cmd("refine changed")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("unknown+changed finds coins", coins[2:] in addrs)
check("refine exact", cmd("refine exact 555001")[0] != "OK 0")
# float
cmd("scan f32 all exact 99.5")
check("float scan", int(cmd("count")[0].split()[1]) >= 1)
# group
cmd("scan i32 heap group 1234567,777")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("group scan finds heap10", heap10[2:] in addrs)
# aob: 1234567 = 0x12D687 -> LE 87 d6 12 00
cmd("aob heap 87d61200")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("aob finds heap10", heap10[2:] in addrs)
# pointer scan to heap10
r = cmd(f"pointer {heap10} heap")
check("pointer scan finds ptr", len(r) > 1)

# --- v2 engine: range / fuzzy / xor / alignment / cap / freeze interval ---
cmd("scan i32 all range 1234500 1234600")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("range scan finds heap10", heap10[2:] in addrs)
cmd("scan f32 all fuzzy 99.0 1.0")
check("fuzzy float scan", int(cmd("count")[0].split()[1]) >= 1)
cmd("scan i32 all fuzzy 555000 10")
addrs = [l.split("\t")[0] for l in cmd("results 0 50")[1:]]
check("fuzzy int scan finds coins", coins[2:] in addrs)
# xor with supplied key: vault plain is 77777 at this point
cmd("scan i32 all xor 77777 0x5A3C9E77")
rows = [l.split("\t") for l in cmd("results 0 50")[1:]]
check("xor key scan finds vault decrypted", any(r[0] == vault[2:] and r[1] == "77777" for r in rows))
# xor auto differential: derive key from 77777, change to 77888, refine exact
cmd("scan i32 all xorauto 77777 cap=4000000")
dummy.stdin.write("vaultadd 111\n"); dummy.stdin.flush(); time.sleep(0.1)
r = cmd("refine exact 77888")
rows = [l.split("\t") for l in cmd("results 0 50")[1:]]
check("xorauto+refine isolates vault", any(r[0] == vault[2:] and r[1] == "77888" for r in rows))
key = [r[3] for r in rows if r[0] == vault[2:]][0]
cmd(f"write {vault} i32 99999 0x{key}")
dummy.stdin.write("vaultadd 0\n"); dummy.stdin.flush(); time.sleep(0.1)
rows = [l.split("\t") for l in cmd("results 0 50")[1:]]
check("xor write encodes", any(r[0] == vault[2:] and r[1] == "99999" for r in rows))
# alignment + cap options parse and bound results
r = cmd("scan i32 all exact 1234567 align=1 cap=5")
check("align/cap options", r[0].startswith("OK") and int(r[0].split()[1]) <= 5)
check("freezeinterval", cmd("freezeinterval 40")[0] == "OK 40")

# --- v2.1 search audit: Moves-like scenario (stable target + 200 decoys) ---
dummy_cmd("resetmoves")
r = cmd("scan i32 game exact 13")
rows = result_rows()
check("game region exact finds moves+decoys",
      moves[2:] in [x[0] for x in rows] and decoys[2:] in [x[0] for x in rows])
check("exact scan readback all == 13", all(x[1] == "13" for x in rows) and len(rows) >= 201)
# refine exact same value after decoys mutate: only true matches survive
dummy_cmd("mutate")
cmd("refine exact 13")
rows = result_rows()
check("refine exact isolates moves, no decoys",
      moves[2:] in [x[0] for x in rows] and decoys[2:] not in [x[0] for x in rows]
      and all(x[1] == "13" for x in rows))
# exact -> one move -> decreased: moves survives, matching-first puts =12 on top
dummy_cmd("resetmoves")
cmd("scan i32 game exact 13")
dummy_cmd("move")
cmd("refine decreased")
rows = result_rows("match=12")
check("decreased keeps moves", moves[2:] in [x[0] for x in rows])
check("matching-first: top row == 12 and header counts matches",
      rows and rows[0][1] == "12")
hdr = cmd("results 0 5 match=12")[0].split()
check("results header reports matching count", len(hdr) >= 3 and int(hdr[2]) >= 1)
# unknown -> move -> decreased isolates moves among decoys
dummy_cmd("resetmoves")
cmd("scan i32 game unknown cap=4000000")
dummy_cmd("move")
r = cmd("refine decreased")
rows = result_rows("match=12")
check("unknown+decreased isolates moves", moves[2:] in [x[0] for x in rows]
      and rows and rows[0][0] == moves[2:])
# float exact readback
cmd("scan f32 game exact 99.5")
rows = result_rows()
check("float exact readback all == 99.5", rows and all(x[1] == "99.5" for x in rows))
# chunk boundaries: values ending/starting/straddling the 4MB scan chunk
bigi = int(big, 16)
for off, val, extra in [(4*1024*1024-4, 987001, ""), (4*1024*1024+8, 987002, ""),
                        (8*1024*1024-2, 987003, "align=1")]:
    cmd(f"scan i32 anon exact {val} {extra}".strip())
    addrs = [x[0] for x in result_rows()]
    check(f"chunk boundary value {val}", format(bigi+off, "x") in addrs)
# game region also covers file-backed rw (.data of the binary / .so data);
# coins holds 555001 at this point in the script, heap10 still 1234567.
cmd("scan i32 game exact 555001")
addrs = [x[0] for x in result_rows()]
check("game region finds file-backed coins", coins[2:] in addrs)
cmd("scan i32 game exact 1234567")
addrs = [x[0] for x in result_rows()]
check("game region finds heap value", heap10[2:] in addrs)

# --- v2.1.1: i64 exact 8 (Rhine's Royal Match screenshot path) ---
dummy_cmd("resetmoves64")
r = cmd("scan i64 game exact 8")
rows = result_rows("match=8")
check("i64 exact 8 finds moves64+decoys64",
      moves64[2:] in [x[0] for x in rows] and decoys64[2:] in [x[0] for x in rows])
check("i64 matching-first: every leading row == 8, header counts them",
      rows and rows[0][1] == "8" and all(x[1] == "8" for x in rows[:51]))
hdr = cmd("results 0 5 match=8")[0].split()
check("i64 header total/matching/unreadable",
      len(hdr) >= 4 and int(hdr[2]) >= 51 and int(hdr[3]) >= 0)
# refresh path: same results call again keeps matching-first order
rows2 = result_rows("match=8")
check("refresh keeps matching-first order",
      [x[0] for x in rows2[:51]] == [x[0] for x in rows[:51]])
# one move: 8 -> 7, decreased refine, match steps to 7
dummy_cmd("move64")
cmd("refine decreased")
rows = result_rows("match=7")
check("i64 decreased keeps moves64, top row == 7",
      rows and rows[0][0] == moves64[2:] and rows[0][1] == "7")
hdr = cmd("results 0 5 match=7")[0].split()
check("i64 decreased header matching >= 1", len(hdr) >= 4 and int(hdr[2]) >= 1)
# changed refine must also keep a usable match ordering (app passes entered value)
dummy_cmd("resetmoves64")
cmd("scan i64 game exact 8")
dummy_cmd("move64")
cmd("refine changed")
rows = result_rows("match=7")
check("i64 changed + match=7 puts moves64 first",
      rows and rows[0][0] == moves64[2:] and rows[0][1] == "7")
# no blank values anywhere; unreadable rows are labeled and sorted last
check("no blank result values", all(x[1] != "" for x in rows))
check("unreadable labeled, never blank",
      all(x[1] == "unreadable" or x[1] != "?" for x in rows))

# freeze: freeze coins at 424242, dummy tries to change, value must hold
cmd(f"freeze {coins} i32 424242")
dummy.stdin.write("set 111\n"); dummy.stdin.flush(); time.sleep(0.35)
check("freeze holds", cmd(f"read {coins} i32")[0] == "OK 424242")
cmd(f"unfreeze {coins}")
dummy.stdin.write("set 222\n"); dummy.stdin.flush(); time.sleep(0.15)
check("unfreeze releases", cmd(f"read {coins} i32")[0] == "OK 222")
# freeze auto-stop: unreadable address must be dropped by the freeze loop
cmd("freeze 0x1000 i32 1")
time.sleep(0.4)
fl = cmd("freezelist")[1:]
check("freeze auto-stops on unreadable address",
      not any(l.split("\t")[0] == "1000" for l in fl))
# --- v2.4: dump / module+offset / fast results / cancel sync ---
r = cmd(f"dump {coins} 64")
check("dump returns hex lines", r[0].startswith("OK") and len(r) == 3 and len(r[1]) == 64)
r = cmd(f"modref {coins}")
check("modref is path+offset", r[0].startswith("OK /") and "+0x" in r[0])
ref = r[0][3:]
path, off = ref.rsplit("+", 1)
r = cmd(f"resolve {off} {path}")
check("resolve round-trips to coins", r[0] == "OK " + coins[2:])
cmd("scan i32 game exact 13")
rows_full = result_rows("match=13")
rows_fast = result_rows("match=13 fast=1")
check("fast results reuse order", [x[0] for x in rows_fast] == [x[0] for x in rows_full])
check("results rows carry module ref column", all(len(x) >= 5 for x in rows_full))
r = cmd(f"pointer {heap10} heap")
check("pointer rows carry module ref column",
      len(r) > 1 and all(len(l.split("\t")) >= 4 for l in r[1:]))
# cancel is fire-and-forget: protocol must stay in sync afterwards
helper.stdin.write("scan i8 all unknown cap=4000000\ncancel\n")
helper.stdin.flush()
lines = []
while True:
    l = helper.stdout.readline().rstrip("\n")
    if l == "END":
        break
    lines.append(l)
print("> scan+cancel =>", lines[:2])
check("cancel stops scan and keeps protocol in sync",
      lines and lines[0].startswith("OK") and "cancelled" in lines[0])
check("ping after cancel", cmd("ping")[0].startswith("OK pong"))
# --- v2.6: ptrchain / batch / alive ---
check("alive reports 1", cmd("alive")[0] == "OK 1")
r = cmd(f"ptrchain {heap10} heap 2")
chain_rows = [l.split("\t") for l in r[1:]]
check("ptrchain depth2 finds ptr2 chain",
      any(len(x) >= 4 and x[0] == ptr2[2:] and x[1] == "0,0" for x in chain_rows))
cmd("scan i32 game exact 13")
r = cmd("writeall i32 777")
check("writeall writes hits", r[0].startswith("OK") and int(r[0].split()[1]) >= 1)
rows = result_rows()
check("writeall value landed", rows and all(x[1] == "777" for x in rows))
r = cmd("freezeall i32 888")
check("freezeall freezes hits", r[0].startswith("OK") and int(r[0].split()[1]) >= 1)
time.sleep(0.3)
rows = result_rows()
check("freezeall value held", rows and all(x[1] == "888" for x in rows))
for x in rows:
    cmd(f"unfreeze 0x{x[0]}")
cmd("quit")
dummy.stdin.write("quit\n"); dummy.stdin.flush()
print("RESULT:", "ALL PASS" if not fails else f"FAILURES {fails}")
sys.exit(1 if fails else 0)
