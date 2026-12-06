/* Measures CPU time spent waiting in the exact libomp used by the Android lab. */
#include <errno.h>
#include <inttypes.h>
#include <omp.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <unistd.h>

enum { THREADS = 4, ROUNDS = 9 };

struct WaitSample {
    int64_t wall_ns;
    int64_t cpu_ns;
};

static int64_t clock_ns(clockid_t clock_id) {
    struct timespec value;
    if (clock_gettime(clock_id, &value) != 0) {
        perror("clock_gettime");
        exit(EXIT_FAILURE);
    }
    return (int64_t)value.tv_sec * 1000000000 + value.tv_nsec;
}

static void sleep_30ms(void) {
    struct timespec remaining = {0, 30000000};
    while (nanosleep(&remaining, &remaining) != 0) {
        if (errno != EINTR) {
            perror("nanosleep");
            exit(EXIT_FAILURE);
        }
    }
}

int main(void) {
    const char *policy = getenv("OMP_WAIT_POLICY");
    const char *blocktime = getenv("KMP_BLOCKTIME");
    if (policy == NULL || getenv("KMP_LIBRARY") != NULL) {
        fputs("Set OMP_WAIT_POLICY and clear KMP_LIBRARY before executing.\n", stderr);
        return EXIT_FAILURE;
    }

    omp_set_dynamic(0);
    omp_display_env(0);
    struct WaitSample samples[ROUNDS][THREADS] = {0};
    int actual_threads = 0;
#pragma omp parallel num_threads(THREADS)
    {
        const int worker = omp_get_thread_num();
#pragma omp master
        {
            actual_threads = omp_get_num_threads();
        }

        for (int round = 0; round < ROUNDS; ++round) {
#pragma omp barrier
            const int64_t wall_start = clock_ns(CLOCK_MONOTONIC);
            const int64_t cpu_start = clock_ns(CLOCK_THREAD_CPUTIME_ID);
            if (worker == 0) {
                sleep_30ms();
            }
#pragma omp barrier
            samples[round][worker].cpu_ns = clock_ns(CLOCK_THREAD_CPUTIME_ID) - cpu_start;
            samples[round][worker].wall_ns = clock_ns(CLOCK_MONOTONIC) - wall_start;
        }
    }

    if (actual_threads != THREADS) {
        fprintf(stderr, "Expected %d threads, got %d.\n", THREADS, actual_threads);
        return EXIT_FAILURE;
    }
    printf("META pid=%ld requested_policy=%s requested_blocktime=%s library=%d effective_blocktime_ms=%d\n",
           (long)getpid(), policy, blocktime == NULL ? "unset" : blocktime,
           kmp_get_library(), kmp_get_blocktime());
    for (int round = 0; round < ROUNDS; ++round) {
        for (int worker = 1; worker < THREADS; ++worker) {
            printf("WAIT round=%d worker=%d wall_ns=%" PRId64 " cpu_ns=%" PRId64 "\n",
                   round, worker, samples[round][worker].wall_ns, samples[round][worker].cpu_ns);
        }
    }
    return EXIT_SUCCESS;
}
