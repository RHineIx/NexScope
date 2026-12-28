// Test-only: exec helper as parent of dummy (yama ptrace_scope=1 on host
// only allows ancestor tracers). Dummy stdin comes from a FIFO, stdout to a file.
#include <fcntl.h>
#include <stdio.h>
#include <sys/stat.h>
#include <unistd.h>
int main(int argc, char** argv) {
    // argv: fifo infofile dummy helper
    unlink(argv[1]); mkfifo(argv[1], 0600);
    pid_t pid = fork();
    if (pid == 0) {
        int in = open(argv[1], O_RDWR);
        int out = open(argv[2], O_WRONLY | O_CREAT | O_TRUNC, 0600);
        dup2(in, 0); dup2(out, 1);
        execl(argv[3], argv[3], (char*)0);
        _exit(127);
    }
    execl(argv[4], argv[4], (char*)0);
    return 127;
}
