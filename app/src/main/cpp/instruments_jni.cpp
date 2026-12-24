// The instruments as Engine.kt sees them.
#include <jni.h>

#include <atomic>
#include <cstdio>
#include <string>
#include <vector>

#include "AudioEngine.h"
#include "instruments/FrozenInstrument.h"
#include "instruments/Instrument.h"
#include "instruments/LiveKeys.h"

using namespace va::instruments;

namespace {

std::string text(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Names in a font are bytes in no stated encoding, and old ones are Latin-1.
// Read as that, every byte is a character, and what Java gets is always valid.
std::string quoted(const std::string& s) {
    std::string out = "\"";
    for (const unsigned char c : s) {
        if (c == '"' || c == '\\') { out += '\\'; out += static_cast<char>(c); }
        else if (c < 0x20 || c == 0x7F) out += ' ';
        else if (c < 0x80) out += static_cast<char>(c);
        else { out += static_cast<char>(0xC0 | (c >> 6)); out += static_cast<char>(0x80 | (c & 0x3F)); }
    }
    return out + "\"";
}

std::atomic<int> gFreezeEpoch{0};

// Made with the first key and kept: the audio callback holds on to it.
LiveKeys& keys() {
    static LiveKeys* one = [] {
        auto* k = new LiveKeys();
        AudioEngine::instance().setLiveSource(k);
        return k;
    }();
    return *one;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_soundPatches(JNIEnv* env, jobject, jstring path) {
    Instrument s;
    std::string err;
    if (!s.open(text(env, path), {}, err)) return env->NewStringUTF(("!" + err).c_str());
    std::string out = "[";
    for (const Patch& p : s.patches()) {
        if (out.size() > 1) out += ',';
        out += '[' + std::to_string(p.bank) + ',' + std::to_string(p.program) + ',' + quoted(p.name) + ']';
    }
    return env->NewStringUTF((out + "]").c_str());
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_freezeNotes(
        JNIEnv* env, jobject, jstring font, jint bank, jint program, jfloat gain, jlongArray frames,
        jintArray pitches, jintArray velocities, jlong length, jstring outPath, jboolean cancellable) {
    const jsize n = env->GetArrayLength(frames);
    if (env->GetArrayLength(pitches) != n || env->GetArrayLength(velocities) != n || length <= 0)
        return env->NewStringUTF("!The notes don't add up");
    std::vector<jlong> at(n);
    std::vector<jint> pitch(n), velocity(n);
    env->GetLongArrayRegion(frames, 0, n, at.data());
    env->GetIntArrayRegion(pitches, 0, n, pitch.data());
    env->GetIntArrayRegion(velocities, 0, n, velocity.data());
    std::vector<Event> events(n);
    for (jsize i = 0; i < n; ++i)
        events[i] = {static_cast<uint64_t>(std::max<jlong>(0, at[i])), velocity[i] > 0 ? EventType::NoteOn : EventType::NoteOff, 0, pitch[i], velocity[i]};
    const int epoch = gFreezeEpoch.load();
    const auto cancelled = [&] { return cancellable == JNI_TRUE && gFreezeEpoch.load(std::memory_order_relaxed) != epoch; };
    std::vector<Span> spans;
    std::string err;
    if (!freeze(text(env, font), {48000, 96, gain}, bank, program, events, static_cast<uint64_t>(length),
                text(env, outPath), err, cancelled, {}, &spans))
        return env->NewStringUTF(("!" + (err.empty() ? std::string("Couldn't play the notes") : err)).c_str());
    std::string out;
    char row[96];
    for (const Span& s : spans) {
        std::snprintf(row, sizeof row, "%llu,%llu,%llu;", static_cast<unsigned long long>(s.inFile),
                      static_cast<unsigned long long>(s.at), static_cast<unsigned long long>(s.frames));
        out += row;
    }
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_freezeCancel(JNIEnv*, jobject) { gFreezeEpoch.fetch_add(1); }

JNIEXPORT void JNICALL Java_org_paw_app_Engine_keysSelect(JNIEnv* env, jobject, jint trackId, jstring font,
                                                          jint bank, jint program, jfloat gain) {
    AudioEngine::instance().setLiveTrack(trackId);
    keys().select(text(env, font), bank, program, gain);
}
JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_keysReady(JNIEnv*, jobject) { return keys().ready() ? JNI_TRUE : JNI_FALSE; }
JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_keysError(JNIEnv* env, jobject) { return env->NewStringUTF(keys().error().c_str()); }
JNIEXPORT void JNICALL Java_org_paw_app_Engine_keysNote(JNIEnv*, jobject, jint pitch, jint velocity) { keys().note(pitch, velocity); }
JNIEXPORT void JNICALL Java_org_paw_app_Engine_keysOff(JNIEnv*, jobject) { keys().allOff(); }

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_transportPlayAfter(JNIEnv*, jobject, jlong countInFrames) {
    return AudioEngine::instance().transportPlayAfter(countInFrames) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jint JNICALL Java_org_paw_app_Engine_outputLatencyFrames(JNIEnv*, jobject) {
    return AudioEngine::instance().outputLatencyFrames();
}

}  // extern "C"
