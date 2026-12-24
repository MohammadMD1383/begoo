/*
 * Begoo: JNI bridge between the app's engine process and tinyasr.
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The shared library built from this file is the unit the app can update on its own, so its
 * surface is deliberately small and versioned: BRIDGE_ABI changes whenever a signature below does,
 * and the app refuses to install an engine whose ABI it does not speak.
 */
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#include "tinyasr.h"

#define BRIDGE_ABI 1
#define ERR_LEN 512
#define MAX_THREADS 4

#ifndef BEGOO_ENGINE_BUILD
#define BEGOO_ENGINE_BUILD 0
#endif

typedef struct {
    tinyasr_models *models;
    int threads;
} engine;

static double monotonic_seconds(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + (double) ts.tv_nsec * 1e-9;
}

static void throw_state(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls != NULL) (*env)->ThrowNew(env, cls, message);
}

/* The engine speaks plain UTF-8 while JNI strings are "modified" UTF-8, so text crosses as bytes. */
static jbyteArray utf8_bytes(JNIEnv *env, const char *text) {
    if (text == NULL) return NULL;
    const size_t n = strlen(text);
    jbyteArray out = (*env)->NewByteArray(env, (jsize) n);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, (jsize) n, (const jbyte *) text);
    return out;
}

/* NUL-terminated copy of a UTF-8 byte array; the caller frees it. NULL for null or empty input. */
static char *copy_utf8(JNIEnv *env, jbyteArray bytes) {
    if (bytes == NULL) return NULL;
    const jsize n = (*env)->GetArrayLength(env, bytes);
    if (n <= 0) return NULL;
    char *text = malloc((size_t) n + 1);
    if (text == NULL) return NULL;
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *) text);
    text[n] = 0;
    return text;
}

/*
 * Keeps the calling thread on the fastest cores and says how many threads to use. A step waits for
 * its slowest thread, so mixing big and little cores is slower than using the big ones alone.
 */
static int pin_to_fast_cores(void) {
    int capacity[CPU_SETSIZE];
    int count = 0, best = 0, fast = 0;
    for (; count < CPU_SETSIZE; count++) {
        char path[80];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", count);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &capacity[count]) != 1) capacity[count] = 0;
        fclose(f);
        if (capacity[count] > best) best = capacity[count];
    }
    if (best > 0) {
        cpu_set_t set;
        CPU_ZERO(&set);
        for (int i = 0; i < count; i++) {
            if (capacity[i] * 10 >= best * 9) {
                CPU_SET(i, &set);
                fast++;
            }
        }
        /* A cpuset may forbid some of these cores; then stay where the system put us. */
        if (sched_setaffinity(0, sizeof set, &set) != 0) fast = 1;
    } else {
        fast = (int) sysconf(_SC_NPROCESSORS_ONLN) / 2;
    }
    if (fast < 1) fast = 1;
    return fast > MAX_THREADS ? MAX_THREADS : fast;
}

JNIEXPORT jint JNICALL
Java_app_begoo_engine_NativeEngine_nativeBridgeAbi(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return BRIDGE_ABI;
}

JNIEXPORT jlong JNICALL
Java_app_begoo_engine_NativeEngine_nativeBuild(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return (jlong) BEGOO_ENGINE_BUILD;
}

JNIEXPORT jint JNICALL
Java_app_begoo_engine_NativeEngine_nativeLibraryVersion(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return (jint) tinyasr_version();
}

typedef struct {
    void *base;
    size_t base_len;
    const uint8_t *data;
} mapping;

/* Maps part of a file. The bundled model is stored uncompressed in the APK, so it is read from there
 * without ever being copied to the phone's storage. */
static int map_range(mapping *m, int fd, jlong offset, jlong length) {
    if (fd < 0 || offset < 0 || length <= 0) return 0;
    const jlong page = (jlong) sysconf(_SC_PAGESIZE);
    const jlong start = offset - offset % page;
    m->base_len = (size_t) (length + (offset - start));
    m->base = mmap64(NULL, m->base_len, PROT_READ, MAP_PRIVATE, fd, (off64_t) start);
    if (m->base == MAP_FAILED) {
        m->base = NULL;
        return 0;
    }
    madvise(m->base, m->base_len, MADV_SEQUENTIAL);
    m->data = (const uint8_t *) m->base + (offset - start);
    return 1;
}

static void unmap(mapping *m) {
    if (m->base != NULL) munmap(m->base, m->base_len);
    m->base = NULL;
}

JNIEXPORT jlong JNICALL
Java_app_begoo_engine_NativeEngine_nativeLoad(JNIEnv *env, jclass cls,
                                              jint model_fd, jlong model_offset, jlong model_length,
                                              jint vad_fd, jlong vad_offset, jlong vad_length) {
    (void) cls;
    char err[ERR_LEN] = "";
    mapping model = {0}, vad = {0};
    engine *e = NULL;
    if (!map_range(&model, model_fd, model_offset, model_length) ||
        !map_range(&vad, vad_fd, vad_offset, vad_length)) {
        snprintf(err, sizeof err, "the model file cannot be read");
    } else {
        tinyasr_models *m = tinyasr_load(model.data, (size_t) model_length, vad.data, (size_t) vad_length,
                                         err, sizeof err);
        if (m != NULL) {
            e = calloc(1, sizeof *e);
            if (e == NULL) {
                tinyasr_free(m);
                snprintf(err, sizeof err, "out of memory");
            } else {
                e->models = m;
                e->threads = pin_to_fast_cores();
                tinyasr_set_threads(m, (uint32_t) e->threads);
            }
        }
    }
    unmap(&model);
    unmap(&vad);
    if (e == NULL) throw_state(env, err[0] ? err : "the model could not be loaded");
    return (jlong) (intptr_t) e;
}

JNIEXPORT jint JNICALL
Java_app_begoo_engine_NativeEngine_nativeThreads(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    const engine *e = (const engine *) (intptr_t) handle;
    return e == NULL ? 0 : e->threads;
}

/* Comma-separated language codes of the model, in its order. */
JNIEXPORT jbyteArray JNICALL
Java_app_begoo_engine_NativeEngine_nativeLanguages(JNIEnv *env, jclass cls, jlong handle) {
    (void) cls;
    const engine *e = (const engine *) (intptr_t) handle;
    if (e == NULL) return NULL;
    char out[1024] = "";
    size_t used = 0;
    const uint32_t n = tinyasr_lang_count(e->models);
    for (uint32_t i = 0; i < n; i++) {
        const char *code = tinyasr_lang(e->models, i);
        if (code == NULL) continue;
        const int w = snprintf(out + used, sizeof out - used, "%s%s", used ? "," : "", code);
        if (w < 0 || (size_t) w >= sizeof out - used) break;
        used += (size_t) w;
    }
    return utf8_bytes(env, out);
}

JNIEXPORT void JNICALL
Java_app_begoo_engine_NativeEngine_nativeFree(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    engine *e = (engine *) (intptr_t) handle;
    if (e == NULL) return;
    tinyasr_free(e->models);
    free(e);
}

JNIEXPORT jlong JNICALL
Java_app_begoo_engine_NativeEngine_nativeSessionNew(JNIEnv *env, jclass cls, jlong handle, jbyteArray language,
                                                    jint beam, jboolean low_cpu, jbyteArray vocabulary) {
    (void) cls;
    const engine *e = (const engine *) (intptr_t) handle;
    if (e == NULL) {
        throw_state(env, "the engine is not loaded");
        return 0;
    }
    char err[ERR_LEN] = "";
    char *lang = copy_utf8(env, language);
    char *words = copy_utf8(env, vocabulary);
    tinyasr_session *s = tinyasr_session_new(e->models, lang, monotonic_seconds, (uint32_t) (beam > 0 ? beam : 0),
                                             low_cpu == JNI_TRUE, err, sizeof err);
    if (s != NULL && words != NULL) tinyasr_session_set_context(s, words, NULL, NULL, 0.0f);
    free(lang);
    free(words);
    if (s == NULL) throw_state(env, err[0] ? err : "the recognizer could not start");
    return (jlong) (intptr_t) s;
}

/* Feeds 16 kHz mono PCM16 and returns the engine's events as UTF-8 JSON. */
JNIEXPORT jbyteArray JNICALL
Java_app_begoo_engine_NativeEngine_nativeSessionPush(JNIEnv *env, jclass cls, jlong session, jshortArray pcm,
                                                     jint length) {
    (void) cls;
    tinyasr_session *s = (tinyasr_session *) (intptr_t) session;
    if (s == NULL || pcm == NULL) return NULL;
    const jsize available = (*env)->GetArrayLength(env, pcm);
    jsize left = length < 0 ? 0 : (length > available ? available : length);
    const jsize n = left;
    float *samples = malloc(sizeof(float) * (size_t) (n > 0 ? n : 1));
    if (samples == NULL) {
        throw_state(env, "out of memory");
        return NULL;
    }
    jshort block[1024];
    jsize at = 0;
    while (left > 0) {
        const jsize take = left > 1024 ? 1024 : left;
        (*env)->GetShortArrayRegion(env, pcm, at, take, block);
        for (jsize i = 0; i < take; i++) samples[at + i] = (float) block[i] / 32768.0f;
        at += take;
        left -= take;
    }
    const char *events = tinyasr_session_push(s, samples, (size_t) n);
    free(samples);
    return utf8_bytes(env, events);
}

JNIEXPORT jbyteArray JNICALL
Java_app_begoo_engine_NativeEngine_nativeSessionFinish(JNIEnv *env, jclass cls, jlong session) {
    (void) cls;
    return utf8_bytes(env, tinyasr_session_finish((tinyasr_session *) (intptr_t) session));
}

JNIEXPORT void JNICALL
Java_app_begoo_engine_NativeEngine_nativeSessionFree(JNIEnv *env, jclass cls, jlong session) {
    (void) env; (void) cls;
    tinyasr_session_free((tinyasr_session *) (intptr_t) session);
}
