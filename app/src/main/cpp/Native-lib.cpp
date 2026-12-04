#include <jni.h>
#include <string>

extern "C"
JNIEXPORT jstring JNICALL
Java_com_flad_MainActivity_nativeStatus(
    JNIEnv* env,
    jobject
) {
    std::string message =
        "FLAD native engine initialized";

    return env->NewStringUTF(message.c_str());
}
