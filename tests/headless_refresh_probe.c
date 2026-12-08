/* Run as a 64-bit Android NDK executable: refresh_probe 30 (or 60). */
#include <android/choreographer.h>
#include <android/looper.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

static AChoreographer *scheduler;
static int count;
static int64_t previous, intervals[90];

static void frame(long timestamp, void *unused) {
    (void)unused;
    if (previous) intervals[count++] = timestamp - previous;
    previous = timestamp;
    if (count < 90) AChoreographer_postFrameCallback(scheduler, frame, NULL);
}

static int compare(const void *a, const void *b) {
    int64_t x = *(const int64_t *)a, y = *(const int64_t *)b;
    return (x > y) - (x < y);
}

int main(int argc, char **argv) {
    int hz = argc == 2 ? atoi(argv[1]) : 0;
    if (hz < 1 || hz > 240 || sizeof(long) != 8) return 2;
    ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
    scheduler = AChoreographer_getInstance();
    if (!scheduler) return 2;
    AChoreographer_postFrameCallback(scheduler, frame, NULL);
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    time_t deadline = now.tv_sec + 12;
    while (count < 90 && now.tv_sec < deadline) {
        ALooper_pollOnce(250, NULL, NULL, NULL);
        clock_gettime(CLOCK_MONOTONIC, &now);
    }
    if (count != 90) { fprintf(stderr, "timeout: %d intervals\n", count); return 1; }
    qsort(intervals, count, sizeof(*intervals), compare);
    printf("expected %d Hz; 90 intervals: p10=%.3f median=%.3f p90=%.3f ms\n",
        hz, intervals[9] / 1e6, intervals[45] / 1e6, intervals[81] / 1e6);
    double period = 1e9 / hz;
    return intervals[9] >= period * .95 && intervals[81] <= period * 1.05 ? 0 : 1;
}
