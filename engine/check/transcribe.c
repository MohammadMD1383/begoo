/*
 * Begoo: transcribes a 16 kHz mono PCM16 WAV on the build machine, the way the app does it.
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 *   transcribe model.tzf silero_vad.onnx language audio.wav
 *
 * Prints one JSON array of engine events per line. scripts/check_engine.py builds and reads it.
 */
#define _GNU_SOURCE
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#include "tinyasr.h"

#define WAV_HEADER 44
#define STEP 3200 /* 200 ms, what the app sends at a time */

static double monotonic_seconds(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + (double) ts.tv_nsec * 1e-9;
}

static uint8_t *read_file(const char *path, size_t *size) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) {
        perror(path);
        exit(1);
    }
    fseek(f, 0, SEEK_END);
    const long n = ftell(f);
    rewind(f);
    uint8_t *data = malloc((size_t) n);
    if (data == NULL || fread(data, 1, (size_t) n, f) != (size_t) n) {
        fprintf(stderr, "%s cannot be read\n", path);
        exit(1);
    }
    fclose(f);
    *size = (size_t) n;
    return data;
}

int main(int argc, char **argv) {
    if (argc != 5) {
        fprintf(stderr, "usage: transcribe model.tzf silero_vad.onnx language audio.wav\n");
        return 2;
    }
    char err[512] = "";
    size_t model_size, vad_size, wav_size;
    uint8_t *model = read_file(argv[1], &model_size);
    uint8_t *vad = read_file(argv[2], &vad_size);
    uint8_t *wav = read_file(argv[4], &wav_size);

    tinyasr_models *models = tinyasr_load(model, model_size, vad, vad_size, err, sizeof err);
    if (models == NULL) {
        fprintf(stderr, "the model does not load: %s\n", err);
        return 1;
    }
    free(model);
    free(vad);
    tinyasr_session *session = tinyasr_session_new(models, argv[3], monotonic_seconds, 4, 0, err, sizeof err);
    if (session == NULL) {
        fprintf(stderr, "no session for %s: %s\n", argv[3], err);
        return 1;
    }
    const size_t samples = wav_size > WAV_HEADER ? (wav_size - WAV_HEADER) / 2 : 0;
    float block[STEP];
    for (size_t at = 0; at < samples;) {
        size_t n = 0;
        for (; n < STEP && at < samples; n++, at++) {
            const uint8_t *p = wav + WAV_HEADER + at * 2;
            block[n] = (float) (int16_t) (p[0] | p[1] << 8) / 32768.0f;
        }
        const char *events = tinyasr_session_push(session, block, n);
        if (events != NULL) puts(events);
    }
    const char *events = tinyasr_session_finish(session);
    if (events != NULL) puts(events);
    tinyasr_session_free(session);
    tinyasr_free(models);
    free(wav);
    return 0;
}
