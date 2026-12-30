#include <jni.h>

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM*, void*) {
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_net_java_openjdk_cacio_ctc_CTCClipboard_nQuerySystemClipboard(JNIEnv*, jclass) {}

JNIEXPORT void JNICALL
Java_net_java_openjdk_cacio_ctc_CTCClipboard_nPutClipboardData(JNIEnv*, jclass, jstring, jstring) {}

JNIEXPORT void JNICALL
Java_net_java_openjdk_cacio_ctc_CTCDesktopPeer_openFile(JNIEnv*, jclass, jstring) {}

JNIEXPORT void JNICALL
Java_net_java_openjdk_cacio_ctc_CTCDesktopPeer_openUri(JNIEnv*, jclass, jstring) {}

}
