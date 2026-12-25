/*
 * The native ABI marker for Coradian's engine layer.
 *
 * Gradle's externalNativeBuild describes an Android project's libraries through
 * CMake's File API, which only lists real library targets; a project that
 * produced nothing but ExternalProject outputs cannot be described. This tiny
 * library is that described target, and it carries the one fact the Kotlin side
 * needs to check: the ABI version of the engine layer, bumped whenever the JNI
 * signatures in llama-jni/ or whisper-jni/ change.
 */
#include <jni.h>

#define CORADIAN_ENGINE_ABI 10

JNIEXPORT jint JNICALL
Java_com_corejbh_coradian_ai_NativeAbi_nativeAbiVersion(JNIEnv * env, jobject) {
    (void) env;
    return CORADIAN_ENGINE_ABI;
}
