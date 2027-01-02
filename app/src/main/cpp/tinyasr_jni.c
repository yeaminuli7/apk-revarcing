/*
 * JNI bridge for dkaraush/tinyasr (Apache-2.0), see include/tinyasr.h upstream.
 *
 * The Rust engine is built as a static library per Android ABI by
 * scripts/build-tinyasr-android.sh and linked into this single shared object,
 * so the app ships one libtinyasr_jni.so per ABI and nothing else.
 *
 * Audio contract: mono float samples in [-1, 1] at 16 kHz. Everything here is
 * called from one worker thread at a time (see TinyAsrEngine.kt).
 */
#include <jni.h>
#include <stdint.h>
#include <string.h>

#include "tinyasr.h"

#define ERR_LEN 1024

static char g_err[ERR_LEN];

static void put_err(const char *msg) {
    if (msg == NULL) {
        g_err[0] = '\0';
        return;
    }
    strncpy(g_err, msg, ERR_LEN - 1);
    g_err[ERR_LEN - 1] = '\0';
}

JNIEXPORT jstring JNICALL
Java_com_example_asr_TinyAsrNative_nativeError(JNIEnv *env, jobject thiz) {
    (void) thiz;
    return (*env)->NewStringUTF(env, g_err);
}

JNIEXPORT jint JNICALL
Java_com_example_asr_TinyAsrNative_nativeVersion(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    return (jint) tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_com_example_asr_TinyAsrNative_nativeLoad(JNIEnv *env, jobject thiz, jstring asrPath,
                                              jstring vadPath) {
    (void) thiz;
    const char *asr = asrPath == NULL ? NULL : (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = vadPath == NULL ? NULL : (*env)->GetStringUTFChars(env, vadPath, NULL);
    put_err(NULL);
    tinyasr_models *models = tinyasr_load_file(asr, vad, g_err, ERR_LEN);
    if (asr != NULL) (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    if (vad != NULL) (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    return (jlong) (intptr_t) models;
}

JNIEXPORT jboolean JNICALL
Java_com_example_asr_TinyAsrNative_nativeSetPara(JNIEnv *env, jobject thiz, jlong handle,
                                                 jstring paraPath) {
    (void) thiz;
    tinyasr_models *models = (tinyasr_models *) (intptr_t) handle;
    if (models == NULL || paraPath == NULL) return JNI_FALSE;
    const char *path = (*env)->GetStringUTFChars(env, paraPath, NULL);
    put_err(NULL);
    int ok = tinyasr_set_para_file(models, path, g_err, ERR_LEN);
    (*env)->ReleaseStringUTFChars(env, paraPath, path);
    return ok == 1 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_asr_TinyAsrNative_nativeSetThreads(JNIEnv *env, jobject thiz, jlong handle,
                                                    jint threads) {
    (void) env;
    (void) thiz;
    tinyasr_models *models = (tinyasr_models *) (intptr_t) handle;
    if (models != NULL) tinyasr_set_threads(models, threads < 1 ? 1u : (uint32_t) threads);
}

JNIEXPORT jstring JNICALL
Java_com_example_asr_TinyAsrNative_nativeLangs(JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    tinyasr_models *models = (tinyasr_models *) (intptr_t) handle;
    if (models == NULL) return NULL;
    char buf[512];
    size_t used = 0;
    buf[0] = '\0';
    uint32_t count = tinyasr_lang_count(models);
    for (uint32_t i = 0; i < count; i++) {
        const char *code = tinyasr_lang(models, i);
        if (code == NULL) continue;
        size_t len = strlen(code);
        if (used + len + 2 >= sizeof buf) break;
        if (used > 0) buf[used++] = ',';
        memcpy(buf + used, code, len);
        used += len;
        buf[used] = '\0';
    }
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT void JNICALL
Java_com_example_asr_TinyAsrNative_nativeFree(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    tinyasr_models *models = (tinyasr_models *) (intptr_t) handle;
    if (models != NULL) tinyasr_free(models);
}

JNIEXPORT jlong JNICALL
Java_com_example_asr_TinyAsrNative_nativeFileNew(JNIEnv *env, jobject thiz, jlong handle,
                                                 jstring lang, jint beam) {
    (void) thiz;
    tinyasr_models *models = (tinyasr_models *) (intptr_t) handle;
    if (models == NULL || lang == NULL) return 0;
    const char *code = (*env)->GetStringUTFChars(env, lang, NULL);
    put_err(NULL);
    tinyasr_file *file = tinyasr_file_new(models, code, (uint32_t) (beam <= 0 ? 0 : beam), g_err,
                                          ERR_LEN);
    (*env)->ReleaseStringUTFChars(env, lang, code);
    return (jlong) (intptr_t) file;
}

JNIEXPORT void JNICALL
Java_com_example_asr_TinyAsrNative_nativeFilePush(JNIEnv *env, jobject thiz, jlong handle,
                                                  jfloatArray pcm, jint offset, jint length) {
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    if (file == NULL || pcm == NULL || length <= 0) return;
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return;
    /* A file run hands over the audio and nothing back: pieces are drained with
     * nativeFileNext, which returns NULL when more audio is needed. */
    tinyasr_file_push(file, samples + offset, (size_t) length);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_example_asr_TinyAsrNative_nativeFileFinish(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    if (file != NULL) tinyasr_file_finish(file);
}

JNIEXPORT jstring JNICALL
Java_com_example_asr_TinyAsrNative_nativeFileNext(JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    if (file == NULL) return NULL;
    const char *json = tinyasr_file_next(file);
    return json == NULL ? NULL : (*env)->NewStringUTF(env, json);
}

JNIEXPORT jfloat JNICALL
Java_com_example_asr_TinyAsrNative_nativeFileProgress(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    return file == NULL ? -1.0f : (jfloat) tinyasr_file_progress(file);
}

JNIEXPORT jfloat JNICALL
Java_com_example_asr_TinyAsrNative_nativeFilePosition(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    return file == NULL ? -1.0f : (jfloat) tinyasr_file_position(file);
}

JNIEXPORT void JNICALL
Java_com_example_asr_TinyAsrNative_nativeFileFree(JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    tinyasr_file *file = (tinyasr_file *) (intptr_t) handle;
    if (file != NULL) tinyasr_file_free(file);
}
