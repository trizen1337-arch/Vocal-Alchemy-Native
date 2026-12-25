// As much of JNI as the app's bridge uses, so that the bridge itself compiles
// unchanged for the browser. A Java object is one of the structs below; the
// page makes and reads them through web_bridge.cpp.
#pragma once
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

using jboolean = uint8_t;
using jshort = int16_t;
using jint = int32_t;
using jlong = int64_t;
using jfloat = float;
using jdouble = double;
using jsize = jint;

#define JNI_TRUE 1
#define JNI_FALSE 0
#define JNICALL
#define JNIEXPORT __attribute__((visibility("default"), used))

struct _jobject {
    virtual ~_jobject() = default;
};
struct _jclass : _jobject {};
struct _jstring : _jobject { std::string v; };
struct _jarray : _jobject {
    virtual jsize size() const = 0;
    virtual void* data() = 0;
};
template <class T> struct JavaArray : _jarray {
    std::vector<T> v;
    jsize size() const override { return static_cast<jsize>(v.size()); }
    void* data() override { return v.data(); }
};
struct _jbooleanArray : JavaArray<jboolean> {};
struct _jshortArray : JavaArray<jshort> {};
struct _jintArray : JavaArray<jint> {};
struct _jlongArray : JavaArray<jlong> {};
struct _jfloatArray : JavaArray<jfloat> {};
// Owns what is in it.
struct _jobjectArray : JavaArray<_jobject*> {
    ~_jobjectArray() override { for (_jobject* o : v) delete o; }
};
// java.util.concurrent.atomic.AtomicBoolean: the page sets it from its thread.
struct JavaFlag : _jobject { int set = 0; };

using jobject = _jobject*;
using jclass = _jclass*;
using jstring = _jstring*;
using jarray = _jarray*;
using jbooleanArray = _jbooleanArray*;
using jshortArray = _jshortArray*;
using jintArray = _jintArray*;
using jlongArray = _jlongArray*;
using jfloatArray = _jfloatArray*;
using jobjectArray = _jobjectArray*;
using jmethodID = const void*;

struct JNIEnv {
    const char* GetStringUTFChars(jstring s, jboolean*) { return s->v.c_str(); }
    void ReleaseStringUTFChars(jstring, const char*) {}
    jstring NewStringUTF(const char* s) { auto* o = new _jstring; o->v = s ? s : ""; return o; }
    jsize GetArrayLength(jarray a) { return a->size(); }
    jobject GetObjectArrayElement(jobjectArray a, jsize i) { return a->v[i]; }
    void SetObjectArrayElement(jobjectArray a, jsize i, jobject o) { a->v[i] = o; }
    // Everything belongs to the array or the call it came in with.
    void DeleteLocalRef(jobject) {}

    template <class A, class T> static void get(A* a, jsize from, jsize n, T* to) { if (n > 0) std::memcpy(to, a->v.data() + from, sizeof(T) * n); }
    template <class A, class T> static void put(A* a, jsize at, jsize n, const T* from) { if (n > 0) std::memcpy(a->v.data() + at, from, sizeof(T) * n); }
    void GetBooleanArrayRegion(jbooleanArray a, jsize f, jsize n, jboolean* to) { get(a, f, n, to); }
    void GetIntArrayRegion(jintArray a, jsize f, jsize n, jint* to) { get(a, f, n, to); }
    void GetLongArrayRegion(jlongArray a, jsize f, jsize n, jlong* to) { get(a, f, n, to); }
    void GetFloatArrayRegion(jfloatArray a, jsize f, jsize n, jfloat* to) { get(a, f, n, to); }
    void SetShortArrayRegion(jshortArray a, jsize f, jsize n, const jshort* from) { put(a, f, n, from); }
    void SetIntArrayRegion(jintArray a, jsize f, jsize n, const jint* from) { put(a, f, n, from); }
    void SetLongArrayRegion(jlongArray a, jsize f, jsize n, const jlong* from) { put(a, f, n, from); }
    void SetFloatArrayRegion(jfloatArray a, jsize f, jsize n, const jfloat* from) { put(a, f, n, from); }
    template <class A> static A* made(jsize n) { auto* a = new A; a->v.resize(n); return a; }
    jshortArray NewShortArray(jsize n) { return made<_jshortArray>(n); }
    jlongArray NewLongArray(jsize n) { return made<_jlongArray>(n); }
    jfloatArray NewFloatArray(jsize n) { return made<_jfloatArray>(n); }
    jobjectArray NewObjectArray(jsize n, jclass, jobject) { return made<_jobjectArray>(n); }

    jclass FindClass(const char*) { return nullptr; }
    jclass GetObjectClass(jobject) { return nullptr; }
    jmethodID GetMethodID(jclass, const char* name, const char*) { return name; }
    // The one method that is ever called: AtomicBoolean.get().
    jboolean CallBooleanMethod(jobject o, jmethodID) { return __atomic_load_n(&static_cast<JavaFlag*>(o)->set, __ATOMIC_RELAXED) ? JNI_TRUE : JNI_FALSE; }
};
