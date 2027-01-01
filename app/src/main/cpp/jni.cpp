// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

#include <jni.h>
#include <sched.h>

#include <cstdio>
#include <string>

#include "engine.h"
#include "summary.h"

namespace {

std::string str(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string r(c);
  env->ReleaseStringUTFChars(s, c);
  return r;
}

void raise(JNIEnv *env, const char *cls, const char *msg) {
  if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass(cls), msg);
}

engine::Progress progress(JNIEnv *env, jobject cb) {
  jmethodID id = env->GetMethodID(env->GetObjectClass(cb), "onProgress", "(F)Z");
  return [=](float p) {
    bool go = env->CallBooleanMethod(cb, id, jfloat(p));
    return go && !env->ExceptionCheck();
  };
}

// Fija el hilo actual a los núcleos más rápidos, como recomienda tinyasr.h. Devuelve cuántos son.
int pinToBigCores() {
  int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
  for (; n < CPU_SETSIZE; n++) {
    char path[64];
    std::snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
    FILE *f = std::fopen(path, "r");
    if (!f) break;
    if (std::fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
    std::fclose(f);
    if (cap[n] > max) max = cap[n];
  }
  cpu_set_t set;
  CPU_ZERO(&set);
  for (int i = 0; i < n; i++)
    if (max > 0 && cap[i] * 10 >= max * 9) {
      CPU_SET(i, &set);
      big++;
    }
  if (big > 0) sched_setaffinity(0, sizeof set, &set);
  return big;
}

template <typename F>
auto guarded(JNIEnv *env, F f) -> decltype(f()) {
  try {
    return f();
  } catch (const engine::Cancelled &) {
    raise(env, "java/util/concurrent/CancellationException", "cancelled");
  } catch (const std::exception &e) {
    raise(env, "java/lang/RuntimeException", e.what());
  }
  return nullptr;
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_comcinco_callscribe_engine_Native_diarize(
    JNIEnv *env, jobject, jstring model, jstring pcm, jint threads, jint chunkMs, jobject cb) {
  return guarded(env, [&]() -> jbyteArray {
    auto r = engine::diarize(str(env, model), str(env, pcm), threads, chunkMs, progress(env, cb));
    jbyteArray a = env->NewByteArray(jsize(r.size()));
    if (a) env->SetByteArrayRegion(a, 0, jsize(r.size()), reinterpret_cast<const jbyte *>(r.data()));
    return a;
  });
}

// Llamar desde un hilo propio: queda fijado a los núcleos rápidos.
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_comcinco_callscribe_engine_Native_transcribe(
    JNIEnv *env, jobject, jstring asr, jstring vad, jstring pcm, jstring lang, jobject cb) {
  return guarded(env, [&]() -> jbyteArray {
    int threads = pinToBigCores();
    std::string r = engine::transcribe(str(env, asr), str(env, vad), str(env, pcm), str(env, lang),
                                       threads, progress(env, cb));
    // Bytes UTF-8: NewStringUTF espera UTF-8 modificado y no admite cualquier carácter.
    jbyteArray a = env->NewByteArray(jsize(r.size()));
    if (a) env->SetByteArrayRegion(a, 0, jsize(r.size()), reinterpret_cast<const jbyte *>(r.data()));
    return a;
  });
}

extern "C" JNIEXPORT void JNICALL Java_com_comcinco_callscribe_engine_Native_checkText(
    JNIEnv *env, jobject, jstring asr, jstring vad) {
  guarded(env, [&]() -> jobject { engine::check_text(str(env, asr), str(env, vad)); return nullptr; });
}

extern "C" JNIEXPORT void JNICALL Java_com_comcinco_callscribe_engine_Native_checkVoices(
    JNIEnv *env, jobject, jstring model) {
  guarded(env, [&]() -> jobject { engine::check_voices(str(env, model)); return nullptr; });
}

// La conversación va en bytes UTF-8 porque puede llevar emojis escritos a mano.
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_comcinco_callscribe_engine_Native_summarize(
    JNIEnv *env, jobject, jstring model, jstring libs, jstring before, jbyteArray talk, jstring after,
    jint threads, jobject cb) {
  return guarded(env, [&]() -> jbyteArray {
    std::string t(size_t(env->GetArrayLength(talk)), '\0');
    env->GetByteArrayRegion(talk, 0, jsize(t.size()), reinterpret_cast<jbyte *>(&t[0]));
    std::string r = engine::summarize(str(env, model), str(env, libs), str(env, before), t, str(env, after),
                                      threads, progress(env, cb));
    jbyteArray a = env->NewByteArray(jsize(r.size()));
    if (a) env->SetByteArrayRegion(a, 0, jsize(r.size()), reinterpret_cast<const jbyte *>(r.data()));
    return a;
  });
}

extern "C" JNIEXPORT void JNICALL Java_com_comcinco_callscribe_engine_Native_checkSummary(
    JNIEnv *env, jobject, jstring model, jstring libs) {
  guarded(env, [&]() -> jobject { engine::check_summary(str(env, model), str(env, libs)); return nullptr; });
}
