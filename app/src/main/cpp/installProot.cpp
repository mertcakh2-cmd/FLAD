#include <jni.h>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_flad_MainActivity_nativeInstallProot(
        JNIEnv* env,
        jobject,
        jstring prootPath) {

    if (prootPath == nullptr) {
        return JNI_FALSE;
    }

    const char* path = env->GetStringUTFChars(prootPath, nullptr);

    if (path == nullptr) {
        return JNI_FALSE;
    }

    struct stat info{};

    bool valid = false;

    if (stat(path, &info) == 0 && S_ISREG(info.st_mode)) {
        if (chmod(path, 0700) == 0 && access(path, X_OK) == 0) {
            valid = true;
        }
    }

    env->ReleaseStringUTFChars(prootPath, path);

    return valid ? JNI_TRUE : JNI_FALSE;
}
