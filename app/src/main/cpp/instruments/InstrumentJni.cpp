// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#if defined(VA_INSTRUMENT_PREVIEW)
#include "MidiImport.h"
#include "FrozenInstrument.h"
#endif
#include <string>
#include <exception>
namespace {
#if defined(VA_INSTRUMENT_PREVIEW)
std::string path(JNIEnv* env,jstring value) {
    if(!value)return {};
    const char* p=env->GetStringUTFChars(value,nullptr);
    if(!p)return {};
    std::string result(p);env->ReleaseStringUTFChars(value,p);return result;
}
#endif
}
extern "C" JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_instrumentAvailable(JNIEnv*,jobject){
#if defined(VA_INSTRUMENT_PREVIEW)
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}
extern "C" JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_freezeMidiInstrument(
    JNIEnv* env,jobject,jstring font,jstring midi,jint bank,jint program,jstring output,jobject cancel){
#if defined(VA_INSTRUMENT_PREVIEW)
    try{
        using namespace va::instruments;
        std::string source=path(env,font), notes=path(env,midi), out=path(env,output),err;
        if(env->ExceptionCheck())return nullptr;
        if(!cancel)return env->NewStringUTF("Missing cancellation token");
        jclass cls=env->GetObjectClass(cancel);
        jmethodID get=cls?env->GetMethodID(cls,"get","()Z"):nullptr;
        if(!get||env->ExceptionCheck())return nullptr;
        auto cancelled=[&](){return env->ExceptionCheck()||env->CallBooleanMethod(cancel,get)==JNI_TRUE||env->ExceptionCheck();};
        MidiImport parsed;
        if(!readMidi(notes,parsed,err))return env->NewStringUTF(err.c_str());
        if(!freeze(source,{},bank,program,parsed.events,parsed.frames,out,err,cancelled)){
            if(env->ExceptionCheck())return nullptr;
            return env->NewStringUTF(err.c_str());
        }
        return env->NewStringUTF("");
    }catch(const std::exception&){return env->NewStringUTF("Instrument import failed");}
#else
    (void)font;(void)midi;(void)bank;(void)program;(void)output;(void)cancel;
    return env->NewStringUTF("Instrument preview not built");
#endif
}
