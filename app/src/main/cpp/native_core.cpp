#include <jni.h>
#include <string>
static bool valid_port(jint p){return p>=1&&p<=65535;}
extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeValidateEndpoint(JNIEnv* e,jobject,jstring ip,jint port){
    if(ip==nullptr||!valid_port(port))return JNI_FALSE;
    const char* raw=e->GetStringUTFChars(ip,nullptr); if(!raw)return JNI_FALSE;
    std::string s(raw);e->ReleaseStringUTFChars(ip,raw);
    return (!s.empty()&&s.find_first_of(" \t\r\n")==std::string::npos)?JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_io_github_alamingamer15ig_simplemessaging_MainActivity_nativeSetMuted(JNIEnv*,jobject,jboolean){
    // WebRTC audio-track mute is connected in the media-engine milestone.
}
