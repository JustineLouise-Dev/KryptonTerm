/* Runs argv on a real PTY. stdin frames: [type][len:2][payload], type 0 = keys, 1 = resize (rows, cols). */
#include <poll.h>
#include <pty.h>
#include <signal.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <unistd.h>

static int readn(int fd, unsigned char *b, int n) {
    for (int got = 0, r; got < n; got += r)
        if ((r = read(fd, b + got, n - got)) <= 0) return 0;
    return 1;
}

int main(int argc, char **argv) {
    static unsigned char buf[65536];
    int fd, st = 0;
    struct winsize ws = {24, 80, 0, 0};
    pid_t pid = argc > 1 ? forkpty(&fd, 0, 0, &ws) : -1;
    if (pid < 0) return 1;
    if (pid == 0) {
        execvp(argv[1], argv + 1);
        _exit(127);
    }
    struct pollfd p[2] = {{0, POLLIN, 0}, {fd, POLLIN, 0}};
    while (poll(p, 2, -1) > 0) {
        if (p[1].revents) {
            int n = read(fd, buf, sizeof buf);
            if (n <= 0 || write(1, buf, n) != n) break;
        }
        if (p[0].revents) {
            unsigned char h[3];
            if (!readn(0, h, 3) || !readn(0, buf, h[1] << 8 | h[2])) break;
            int n = h[1] << 8 | h[2];
            if (h[0] == 1) {
                ws.ws_row = buf[0] << 8 | buf[1];
                ws.ws_col = buf[2] << 8 | buf[3];
                ioctl(fd, TIOCSWINSZ, &ws);
            } else if (write(fd, buf, n) != n) break;
        }
    }
    close(fd);   /* hangs up the foreground job */
    kill(pid, SIGHUP);
    waitpid(pid, &st, 0);
    return WIFEXITED(st) ? WEXITSTATUS(st) : 1;
}
