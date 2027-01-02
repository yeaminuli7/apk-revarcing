/*
 * JNI bridge for dkaraush/tinytranslate (Apache-2.0), see include/tinytranslate.h.
 *
 * The Rust engine is built as a static library per Android ABI by
 * scripts/build-tinytranslate-android.sh and linked into this single shared
 * object, so the app ships one libtinytranslate_jni.so per ABI and nothing else.
 *
 * Pack layout (uncompressed .ttpack files, host un-gzips them):
 *   core.ttpack              once, shared by every language pair
 *   <lang>.ttpack            vocabulary + quantised embeddings, once per language
 *   <lang>_in.ttpack         source encoder, once per source language
 *   <lang>_out.ttpack        target decoder, once per target language
 *
 * Every entry point is called from one worker thread at a time (see
 * TinyTranslateEngine.kt); the registry below exists so that a translator can
 * never be freed while a translate call is running on another thread.
 */
#include <jni.h>
#include <stdint.h>
#include <string.h>

#include "tinytranslate.h"

#define ERR_LEN 1024

static char g_err[ERR_LEN];

/* Speech-like controls: the app always asks for plain conversational register. */
#define CTRL_INFORMAL (1u << 1)

static void put_err(const char *msg) {
    if (msg == NULL) {
        g_err[0] = '\0';
        return;
    }
    strncpy(g_err, msg, ERR_LEN - 1);
    g_err[ERR_LEN - 1] = '\0';
}

JNIEXPORT jstring JNICALL
Java_com_example_translate_TinyTranslateNative_nativeError(JNIEnv *env, jobject thiz) {
    (void) thiz;
    return (*env)->NewStringUTF(env, g_err);
}

JNIEXPORT jint JNICALL
Java_com_example_translate_TinyTranslateNative_nativeVersion(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    return (jint) tinytranslate_version();
}

JNIEXPORT jlong JNICALL
Java_com_example_translate_TinyTranslateNative_nativeCoreLoad(JNIEnv *env, jobject thiz,
                                                             jstring corePath) {
    (void) thiz;
    if (corePath == NULL) return 0;
    const char *path = (*env)->GetStringUTFChars(env, corePath, NULL);
    put_err(NULL);
    tinytranslate_core *core = tinytranslate_core_load_file(path, g_err, ERR_LEN);
    (*env)->ReleaseStringUTFChars(env, corePath, path);
    return (jlong) (intptr_t) core;
}

JNIEXPORT void JNICALL
Java_com_example_translate_TinyTranslateNative_nativeCoreFree(JNIEnv *env, jobject thiz,
                                                             jlong core) {
    (void) env;
    (void) thiz;
    if (core != 0) tinytranslate_core_free((tinytranslate_core *) (intptr_t) core);
}

JNIEXPORT jlong JNICALL
Java_com_example_translate_TinyTranslateNative_nativeLoad(JNIEnv *env, jobject thiz, jlong core,
                                                          jstring srcLangPath, jstring srcInPath,
                                                          jstring tgtLangPath, jstring tgtOutPath,
                                                          jint threads) {
    (void) thiz;
    if (core == 0 || srcLangPath == NULL || srcInPath == NULL || tgtLangPath == NULL ||
        tgtOutPath == NULL) {
        put_err("missing pack path");
        return 0;
    }
    const char *src_lang = (*env)->GetStringUTFChars(env, srcLangPath, NULL);
    const char *src_in = (*env)->GetStringUTFChars(env, srcInPath, NULL);
    const char *tgt_lang = (*env)->GetStringUTFChars(env, tgtLangPath, NULL);
    const char *tgt_out = (*env)->GetStringUTFChars(env, tgtOutPath, NULL);

    put_err(NULL);
    tinytranslate_translator *tr = tinytranslate_load_file(
        (const tinytranslate_core *) (intptr_t) core, src_lang, src_in, tgt_lang, tgt_out,
        g_err, ERR_LEN);
    if (tr != NULL && threads > 0) {
        tinytranslate_set_threads(tr, (uint32_t) threads);
    }

    (*env)->ReleaseStringUTFChars(env, srcLangPath, src_lang);
    (*env)->ReleaseStringUTFChars(env, srcInPath, src_in);
    (*env)->ReleaseStringUTFChars(env, tgtLangPath, tgt_lang);
    (*env)->ReleaseStringUTFChars(env, tgtOutPath, tgt_out);
    return (jlong) (intptr_t) tr;
}

JNIEXPORT void JNICALL
Java_com_example_translate_TinyTranslateNative_nativeFree(JNIEnv *env, jobject thiz, jlong tr) {
    (void) env;
    (void) thiz;
    if (tr != 0) tinytranslate_free((tinytranslate_translator *) (intptr_t) tr);
}

/*
 * Translates one subtitle line. `informal` keeps the register conversational
 * (the model has a dedicated control bit for it), which is what makes everyday
 * speech stay everyday speech instead of turning into textbook wording.
 * Returns NULL on failure; the reason is in nativeError().
 */
JNIEXPORT jstring JNICALL
Java_com_example_translate_TinyTranslateNative_nativeTranslate(JNIEnv *env, jobject thiz, jlong tr,
                                                              jstring text, jint beam,
                                                              jboolean informal) {
    (void) thiz;
    if (tr == 0 || text == NULL) return NULL;
    const char *src = (*env)->GetStringUTFChars(env, text, NULL);
    if (src == NULL) return NULL;

    uint16_t ctrl = informal ? (uint16_t) CTRL_INFORMAL : (uint16_t) 0;
    put_err(NULL);
    char *out = tinytranslate_translate((const tinytranslate_translator *) (intptr_t) tr, src,
                                        strlen(src), 0, (uint32_t) beam, ctrl, NULL);
    (*env)->ReleaseStringUTFChars(env, text, src);

    if (out == NULL) {
        put_err("translation failed");
        return NULL;
    }
    jstring result = (*env)->NewStringUTF(env, out);
    tinytranslate_string_free(out);
    return result;
}
