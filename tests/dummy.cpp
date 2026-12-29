#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <sys/mman.h>
#include <unistd.h>
static volatile int32_t g_coins = 1234567;
static volatile float g_hp = 99.5f;
static volatile uint32_t g_vaultEnc = 77777u ^ 0x5A3C9E77u;
// Moves-like scenario: one stable target + many decoys sharing its value.
static volatile int32_t g_moves = 13;
static volatile int32_t* g_decoys = nullptr;
static const int kDecoys = 200;
static void resetMoves() {
    g_moves = 13;
    for (int i = 0; i < kDecoys; i++) g_decoys[i] = 13;
}
// i64 Moves-like scenario (Rhine searched Royal Match Moves as i64 = 8).
static volatile int64_t g_moves64 = 8;
static volatile int64_t* g_decoys64 = nullptr;
static const int kDecoys64 = 50;
static void resetMoves64() {
    g_moves64 = 8;
    for (int i = 0; i < kDecoys64; i++) g_decoys64[i] = 8;
}
int main() {
    int32_t* heap = (int32_t*)malloc(4096);
    memset(heap, 0, 4096);
    heap[10] = 1234567;
    heap[11] = 777;
    int32_t** ptr = (int32_t**)malloc(8);
    *ptr = &heap[10];
    int32_t*** ptr2 = (int32_t***)malloc(8);
    *ptr2 = ptr;
    g_decoys = (int32_t*)malloc(kDecoys * 4);
    resetMoves();
    g_decoys64 = (int64_t*)malloc(kDecoys64 * 8);
    resetMoves64();
    // 8MB anon mapping for chunk-boundary scan tests (helper chunk = 4MB).
    uint8_t* big = (uint8_t*)mmap(nullptr, 12u << 20, PROT_READ | PROT_WRITE,
                                   MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    memset(big, 0, 12u << 20);
    const size_t kChunk = 4u << 20;
    int32_t v1 = 987001, v2 = 987002, v3 = 987003;
    memcpy(big + kChunk - 4, &v1, 4);       // ends exactly at chunk boundary
    memcpy(big + kChunk + 8, &v2, 4);       // just after chunk boundary
    memcpy(big + 2 * kChunk - 2, &v3, 4);   // unaligned, straddles boundary
    printf("pid=%d coins=%p hp=%p heap10=%p ptr=%p ptr2=%p vault=%p moves=%p decoys=%p big=%p moves64=%p decoys64=%p\n",
           getpid(), (void*)&g_coins, (void*)&g_hp, (void*)&heap[10], (void*)ptr, (void*)ptr2,
           (void*)&g_vaultEnc, (void*)&g_moves, (void*)g_decoys, (void*)big,
           (void*)&g_moves64, (void*)g_decoys64);
    fflush(stdout);
    char line[128];
    while (fgets(line, sizeof line, stdin)) {
        if (strncmp(line, "set", 3) == 0) g_coins = atoi(line + 4);
        if (strncmp(line, "get", 3) == 0) { printf("coins=%d heap10=%d hp=%f\n", g_coins, heap[10], (double)g_hp); fflush(stdout); }
        if (strncmp(line, "vaultadd", 8) == 0)
            g_vaultEnc = (uint32_t)((int32_t)(g_vaultEnc ^ 0x5A3C9E77u) + atoi(line + 9)) ^ 0x5A3C9E77u;
        if (strncmp(line, "resetmoves64", 12) == 0) resetMoves64();
        else if (strncmp(line, "resetmoves", 10) == 0) resetMoves();
        if (strncmp(line, "move64", 6) == 0) {
            g_moves64 -= 1;
            for (int i = 0; i < kDecoys64; i++) g_decoys64[i] = 200000 + i * 104729;
        }
        // One game move: target decrements, every decoy mutates away.
        if (strncmp(line, "move", 4) == 0 && strncmp(line, "move64", 6) != 0 && strncmp(line, "moveset", 7) != 0) {
            g_moves -= 1;
            for (int i = 0; i < kDecoys; i++) g_decoys[i] = 100000 + i * 7919;
        }
        // Decoys mutate, target stays (refine-exact isolation).
        if (strncmp(line, "mutate", 6) == 0)
            for (int i = 0; i < kDecoys; i++) g_decoys[i] = -500000 - i * 104729;
        if (strncmp(line, "quit", 4) == 0) break;
    }
    return 0;
}
