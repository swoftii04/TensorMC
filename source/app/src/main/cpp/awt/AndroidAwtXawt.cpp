#include <jni.h>

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM*, void*) {
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL Java_java_awt_AWTEvent_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_AWTEvent_nativeSetSource(JNIEnv*, jobject, jobject) {}
JNIEXPORT void JNICALL Java_java_awt_Button_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Checkbox_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_CheckboxMenuItem_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Choice_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Component_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Container_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Cursor_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Cursor_finalizeImpl(JNIEnv*, jclass, jlong) {}
JNIEXPORT void JNICALL Java_java_awt_Dialog_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Event_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_FileDialog_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Frame_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Insets_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_KeyboardFocusManager_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Label_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Menu_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_MenuBar_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_MenuComponent_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_MenuItem_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_ScrollPane_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Scrollbar_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_TextArea_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_TextField_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_TrayIcon_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_Window_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_event_InputEvent_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_event_KeyEvent_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_java_awt_event_MouseEvent_initIDs(JNIEnv*, jclass) {}
JNIEXPORT void JNICALL Java_sun_awt_SunToolkit_closeSplashScreen(JNIEnv*, jclass) {}
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_check_1gtk(JNIEnv*, jclass, jint) { return JNI_FALSE; }
JNIEXPORT jint JNICALL Java_sun_awt_UNIXToolkit_get_1gtk_1version(JNIEnv*, jclass) { return 1; }
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_gtkCheckVersionImpl(JNIEnv*, jobject, jint, jint, jint) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_load_1gtk(JNIEnv*, jclass, jint, jboolean) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_load_1gtk_1icon(JNIEnv*, jobject, jstring) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_load_1stock_1icon(JNIEnv*, jobject, jint, jstring, jint, jint, jstring) { return JNI_FALSE; }
JNIEXPORT void JNICALL Java_sun_awt_UNIXToolkit_nativeSync(JNIEnv*, jobject) {}
JNIEXPORT jboolean JNICALL Java_sun_awt_UNIXToolkit_unload_1gtk(JNIEnv*, jclass) { return JNI_FALSE; }

}
