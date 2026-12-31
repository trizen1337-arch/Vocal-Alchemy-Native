#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <iterator>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "ClipFx.h"
#include "KeyFinder.h"
#include "MixTone.h"
#include "SoundMap.h"
#include "TempoFinder.h"
#include "AudioEngine.h"
#include "EffectHost.h"
#include "Mixdown.h"
#include "Routing.h"
#include "Peaks.h"

namespace {

std::string toStdString(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

std::vector<std::string> toStringVector(JNIEnv* env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.reserve(n);
    for (jsize i = 0; i < n; ++i) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.push_back(toStdString(env, s));
        env->DeleteLocalRef(s);
    }
    return out;
}

std::vector<int64_t> toLongVector(JNIEnv* env, jlongArray arr) {
    std::vector<int64_t> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.resize(n);
    env->GetLongArrayRegion(arr, 0, n, reinterpret_cast<jlong*>(out.data()));
    return out;
}

std::vector<std::vector<float>> toFloatArrays(JNIEnv* env, jobjectArray arr) {
    std::vector<std::vector<float>> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.resize(n);
    for (jsize i = 0; i < n; ++i) {
        auto fa = static_cast<jfloatArray>(env->GetObjectArrayElement(arr, i));
        if (fa) {
            const jsize m = env->GetArrayLength(fa);
            out[i].resize(m);
            env->GetFloatArrayRegion(fa, 0, m, out[i].data());
            env->DeleteLocalRef(fa);
        }
    }
    return out;
}

std::vector<uint8_t> toBoolVector(JNIEnv* env, jbooleanArray arr) {
    std::vector<uint8_t> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.resize(n);
    env->GetBooleanArrayRegion(arr, 0, n, reinterpret_cast<jboolean*>(out.data()));
    return out;
}

std::vector<float> toFloatVector(JNIEnv* env, jfloatArray arr) {
    std::vector<float> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.resize(n);
    env->GetFloatArrayRegion(arr, 0, n, out.data());
    return out;
}

// Track.routingWords() packs the same layout for Android and the web studio.
// Decode only on the caller's thread, never in the audio callback.
Routing toRouting(JNIEnv* env, jintArray words) {
    const jsize n = words ? env->GetArrayLength(words) : 0;
    if (n < 5) return {};
    std::vector<jint> data(n);
    env->GetIntArrayRegion(words, 0, n, data.data());
    size_t i = 0;
    auto value = [](jint bits) {
        float f;
        static_assert(sizeof(f) == sizeof(bits));
        std::memcpy(&f, &bits, sizeof(f));
        return f;
    };
    auto lane = [&](std::vector<Routing::Point>& line) {
        if (i >= data.size()) return false;
        const size_t count = data[i++];
        if (count > (data.size() - i) / 2) return false;
        line.reserve(count);
        for (size_t p = 0; p < count; ++p, i += 2) line.push_back({data[i], value(data[i + 1])});
        return true;
    };
    Routing result;
    result.bus = data[i++] != 0;
    result.output = data[i++];
    if (!lane(result.gain) || !lane(result.pan) || i >= data.size()) return {};
    const size_t count = data[i++];
    if (count > (data.size() - i) / 4) return {};
    for (size_t s = 0; s < count; ++s) {
        if (data.size() - i < 4) return {};
        Routing::Send send{data[i], value(data[i + 1]), data[i + 2] != 0, {}};
        i += 3;
        if (!lane(send.automation)) return {};
        result.sends.push_back(std::move(send));
    }
    if (i != data.size()) return {};
    return result;
}

// Keeps the arrays' order: the clip list is a stack (later clips play over
// earlier ones where they overlap, see Timeline.h), so index i here is index i
// of the song's clip list.
std::vector<ClipRef> toClips(JNIEnv* env, jobjectArray paths, jlongArray srcStarts,
                             jlongArray lengths, jlongArray timelineStarts,
                             jlongArray fadeIns, jlongArray fadeOuts, jfloatArray gains) {
    const std::vector<std::string> p = toStringVector(env, paths);
    const std::vector<int64_t> ss = toLongVector(env, srcStarts);
    const std::vector<int64_t> ln = toLongVector(env, lengths);
    const std::vector<int64_t> ts = toLongVector(env, timelineStarts);
    const std::vector<int64_t> fi = toLongVector(env, fadeIns);
    const std::vector<int64_t> fo = toLongVector(env, fadeOuts);
    const std::vector<float> g = toFloatVector(env, gains);
    std::vector<ClipRef> clips;
    const size_t n = std::min(std::min(p.size(), ss.size()), std::min(ln.size(), ts.size()));
    clips.reserve(n);
    for (size_t i = 0; i < n; ++i)
        clips.push_back({p[i], ss[i], ln[i], ts[i], i < fi.size() ? fi[i] : 0,
                         i < fo.size() ? fo[i] : 0, i < g.size() ? g[i] : 1.0f});
    joinRuns(clips);
    return clips;
}

// Mixdown is assembled across several JNI calls (avoids JSON parsing in C++);
// control-side single-threaded by the Kotlin caller.
std::vector<MixdownTrack> gMixTracks;
MixdownTrack gMixMaster;
SampleBank gMixBank;
HitList gMixHits;
std::atomic<bool> gMixCancel{false};
std::atomic<int> gMixPermille{0};

// Sounds that are in use, by where they come from: a bank that only plays them
// another way, or has one more, reads nothing twice. A take never changes.
std::mutex gSoundsMutex;
std::map<std::string, std::pair<std::weak_ptr<const std::vector<float>>, uint64_t>> gSounds;

bool loadSound(const std::string& path, int64_t start, int64_t length, Sample& out) {
    const std::string key = path + '|' + std::to_string(start) + '|' + std::to_string(length);
    {
        std::lock_guard<std::mutex> lock(gSoundsMutex);
        auto it = gSounds.find(key);
        if (it != gSounds.end()) {
            if (SampleAudio audio = it->second.first.lock()) {
                out.frames = static_cast<int64_t>(audio->size() / 2);
                out.audio = std::move(audio);
                out.id = it->second.second;
                return true;
            }
        }
        for (auto i = gSounds.begin(); i != gSounds.end();) i = i->second.first.expired() ? gSounds.erase(i) : std::next(i);
    }
    std::string err;
    if (!loadSampleSlice(path, start, length, out, err)) return false;
    std::lock_guard<std::mutex> lock(gSoundsMutex);
    gSounds[key] = {out.audio, out.id};
    return true;
}

// How each sample is played, kShapeStride numbers for each in the order of
// Engine.SHAPE_*. Times are in frames.
constexpr size_t kShapeStride = 11;

SampleShape shapeOf(const float* v) {
    SampleShape s;
    s.gain = std::max(0.0f, v[0]);
    s.pan = std::clamp(v[1], -1.0f, 1.0f);
    s.rate = std::clamp(static_cast<double>(v[2]), 0.05, 8.0);
    s.from = static_cast<int64_t>(v[3]);
    s.to = v[4] < 0.0f ? -1 : static_cast<int64_t>(v[4]);
    s.fadeIn = static_cast<int>(std::max(0.0f, v[5]));
    s.fadeOut = static_cast<int>(std::max(0.0f, v[6]));
    s.reverse = v[7] > 0.5f;
    s.cutsItself = v[8] > 0.5f;
    s.hold = v[9] > 0.5f;
    s.group = static_cast<int>(v[10]);
    return s;
}

std::unique_ptr<SampleBank> loadBank(JNIEnv* env, jintArray trackIds, jobjectArray paths,
                                     jlongArray srcStarts, jlongArray lengths, jfloatArray shapes, jint* loaded) {
    const std::vector<std::string> p = toStringVector(env, paths);
    const std::vector<int64_t> ss = toLongVector(env, srcStarts);
    const std::vector<int64_t> ln = toLongVector(env, lengths);
    const std::vector<float> sh = toFloatVector(env, shapes);
    std::vector<jint> ids(trackIds ? env->GetArrayLength(trackIds) : 0);
    if (!ids.empty()) env->GetIntArrayRegion(trackIds, 0, ids.size(), ids.data());
    const size_t n = std::min(std::min(p.size(), ids.size()), std::min(ss.size(), ln.size()));

    auto bank = std::make_unique<SampleBank>();
    bank->samples.resize(n);
    *loaded = 0;
    for (size_t i = 0; i < n; ++i) {
        bank->samples[i].trackId = ids[i];
        if (loadSound(p[i], ss[i], ln[i], bank->samples[i])) ++*loaded;
        if (sh.size() >= (i + 1) * kShapeStride) bank->samples[i].shape = shapeOf(sh.data() + i * kShapeStride);
    }
    return bank;
}

// Hits sorted by frame, as the voice pool's search needs.
std::unique_ptr<HitList> toHits(JNIEnv* env, jlongArray frames, jintArray samples,
                                jfloatArray velocities, jintArray held, jlong loopFrames) {
    const std::vector<int64_t> f = toLongVector(env, frames);
    const std::vector<float> v = toFloatVector(env, velocities);
    std::vector<jint> s(samples ? env->GetArrayLength(samples) : 0);
    if (!s.empty()) env->GetIntArrayRegion(samples, 0, s.size(), s.data());
    std::vector<jint> h(held ? env->GetArrayLength(held) : 0);
    if (!h.empty()) env->GetIntArrayRegion(held, 0, h.size(), h.data());
    auto list = std::make_unique<HitList>();
    const size_t n = std::min(std::min(f.size(), s.size()), v.size());
    list->hits.reserve(n);
    for (size_t i = 0; i < n; ++i) list->hits.push_back({f[i], s[i], v[i], i < h.size() ? h[i] : 0});
    std::stable_sort(list->hits.begin(), list->hits.end(),
                     [](const SampleHit& a, const SampleHit& b) { return a.frame < b.frame; });
    list->loopFrames = loopFrames;
    return list;
}

}  // namespace

extern "C" {

// ---- Persistent recorder engine ----

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_openStreams(
        JNIEnv* env, jobject, jint inputDeviceId, jint outputDeviceId, jint sampleRate,
        jboolean builtinMic) {
    return env->NewStringUTF(AudioEngine::instance()
                                     .openStreams(inputDeviceId, outputDeviceId, sampleRate,
                                                  builtinMic)
                                     .c_str());
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_openDemandStreams(
        JNIEnv* env, jobject, jint inputDeviceId, jint outputDeviceId, jint sampleRate, jboolean builtinMic) {
    const auto error = AudioEngine::instance().openDemandStreams(inputDeviceId, outputDeviceId, sampleRate, builtinMic);
    return env->NewStringUTF(error.c_str());
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_releaseIdleInput(JNIEnv*, jobject) {
    AudioEngine::instance().releaseIdleInput();
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setAudioDiagnostics(JNIEnv*, jobject, jboolean enabled) {
    AudioEngine::instance().setAudioDiagnostics(enabled != JNI_FALSE);
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_audioDiagnostics(JNIEnv* env, jobject) {
    const auto report = AudioEngine::instance().audioDiagnostics();
    return env->NewStringUTF(report.c_str());
}

#ifndef __EMSCRIPTEN__
JNIEXPORT jstring JNICALL Java_org_paw_app_ui_InputCalibrationBridge_begin(JNIEnv* env, jobject, jboolean quiet) {
    const auto error = AudioEngine::instance().beginInputCalibration(quiet != JNI_FALSE);
    return env->NewStringUTF(error.c_str());
}

JNIEXPORT jstring JNICALL Java_org_paw_app_ui_InputCalibrationBridge_status(JNIEnv* env, jobject) {
    const auto status = AudioEngine::instance().inputCalibrationStatus();
    return env->NewStringUTF(status.c_str());
}

JNIEXPORT jlong JNICALL Java_org_paw_app_ui_InputCalibrationBridge_version(JNIEnv*, jobject) {
    return AudioEngine::instance().inputCalibrationVersion();
}

JNIEXPORT jstring JNICALL Java_org_paw_app_ui_InputCalibrationBridge_finish(JNIEnv* env, jobject, jlong version) {
    const auto report = AudioEngine::instance().finishInputCalibration(version);
    return env->NewStringUTF(report.c_str());
}

JNIEXPORT jboolean JNICALL Java_org_paw_app_ui_InputCalibrationBridge_inputLost(JNIEnv*, jobject, jlong version) {
    return AudioEngine::instance().calibrationInputLost(version) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL Java_org_paw_app_ui_InputCalibrationBridge_peak(JNIEnv*, jobject) {
    return AudioEngine::instance().inputCalibrationPeak();
}

JNIEXPORT void JNICALL Java_org_paw_app_ui_InputCalibrationBridge_cancel(JNIEnv*, jobject) {
    AudioEngine::instance().cancelInputCalibration();
}
#endif

JNIEXPORT void JNICALL Java_org_paw_app_Engine_closeStreams(JNIEnv*, jobject) {
    AudioEngine::instance().closeStreams();
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_routeLatencyFrames(JNIEnv*, jobject) {
    return AudioEngine::instance().routeLatencyFrames();
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_songLateFrames(JNIEnv*, jobject) {
    return AudioEngine::instance().songLateFrames();
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setInputGain(JNIEnv*, jobject, jfloat gain) {
    AudioEngine::instance().setInputGain(gain);
}

// Song-scoped mutations all carry the caller's song generation: the engine
// drops (and counts) anything issued by a controller whose song has been
// closed. See AudioEngine.h.

JNIEXPORT void JNICALL Java_org_paw_app_Engine_openSong(JNIEnv*, jobject, jlong gen) {
    AudioEngine::instance().openSong(gen);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_syncClips(
        JNIEnv* env, jobject, jlong gen, jint trackId, jobjectArray paths, jlongArray srcStarts,
        jlongArray lengths, jlongArray timelineStarts, jlongArray fadeIns, jlongArray fadeOuts,
        jfloatArray clipGains) {
    AudioEngine::instance().syncTrackClips(
            gen, trackId,
            toClips(env, paths, srcStarts, lengths, timelineStarts, fadeIns, fadeOuts,
                    clipGains));
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setMetronome(
        JNIEnv*, jobject, jlong gen, jboolean enabled, jfloat bpm, jint beatsPerBar) {
    AudioEngine::instance().setMetronome(gen, enabled, bpm, beatsPerBar);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setLoop(
        JNIEnv*, jobject, jlong gen, jboolean enabled, jlong startFrame, jlong endFrame) {
    AudioEngine::instance().setLoop(gen, enabled, startFrame, endFrame);
}

// Reads every slice here, on the caller's thread, before the engine takes its
// lock. A slice that fails to load stays in the bank as silence so the
// indices the UI triggers by still line up. Returns how many loaded.
JNIEXPORT jint JNICALL Java_org_paw_app_Engine_setSamples(
        JNIEnv* env, jobject, jlong gen, jintArray trackIds, jobjectArray paths,
        jlongArray srcStarts, jlongArray lengths, jfloatArray shapes) {
    jint loaded = 0;
    AudioEngine::instance().setSamples(
            gen, loadBank(env, trackIds, paths, srcStarts, lengths, shapes, &loaded));
    return loaded;
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setHits(JNIEnv* env, jobject, jlong gen,
                                                           jlongArray frames, jintArray samples,
                                                           jfloatArray velocities, jintArray held) {
    AudioEngine::instance().setHits(gen, toHits(env, frames, samples, velocities, held, 0));
}

// loopFrames 0 stops the preview.
JNIEXPORT void JNICALL Java_org_paw_app_Engine_setPreview(JNIEnv* env, jobject, jlong gen,
                                                              jlongArray frames, jintArray samples,
                                                              jfloatArray velocities, jintArray held,
                                                              jlong loopFrames, jlong lead,
                                                              jdouble clickFrames, jint clicksPerBar,
                                                              jboolean clickAlong) {
    std::unique_ptr<HitList> list;
    if (loopFrames > 0) {
        list = toHits(env, frames, samples, velocities, held, loopFrames);
        list->lead = lead;
        list->clickFrames = clickFrames;
        list->clicksPerBar = clicksPerBar;
        list->clickAlong = clickAlong;
    }
    AudioEngine::instance().setPreview(gen, std::move(list));
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_triggerSample(JNIEnv*, jobject, jint index,
                                                                 jfloat velocity) {
    AudioEngine::instance().triggerSample(index, velocity);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_deck(JNIEnv*, jobject, jint what, jint index, jfloat a, jfloat b) {
    AudioEngine::instance().deck(what, index, a, b);
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_deckPlace(JNIEnv*, jobject) {
    return static_cast<jint>(AudioEngine::instance().deckPlace());
}

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_deckTurning(JNIEnv*, jobject) {
    return AudioEngine::instance().deckTurning() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_removeTrack(JNIEnv*, jobject, jlong gen,
                                                               jint trackId) {
    AudioEngine::instance().removeTrack(gen, trackId);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setTrackParams(
        JNIEnv*, jobject, jlong gen, jint trackId, jfloat gain, jfloat pan, jboolean mute,
        jboolean solo, jboolean armed, jint inputMode, jboolean monitor) {
    AudioEngine::instance().setTrackParams(gen, trackId, gain, pan, mute, solo, armed, inputMode,
                                           monitor);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setTrackVoice(JNIEnv*, jobject, jlong gen, jint trackId, jboolean voice) {
    AudioEngine::instance().setTrackVoice(gen, trackId, voice);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setRouting(JNIEnv* env, jobject, jlong gen, jint trackId, jintArray words) {
    AudioEngine::instance().setRouting(gen, trackId, toRouting(env, words));
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_transportPlayPause(JNIEnv*, jobject) {
    return AudioEngine::instance().transportPlayPause();
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_transportStopAll(JNIEnv*, jobject) {
    AudioEngine::instance().transportStopAll();
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_transportSeek(JNIEnv*, jobject, jlong frame) {
    AudioEngine::instance().seek(frame);
}

JNIEXPORT jlong JNICALL Java_org_paw_app_Engine_playheadFrame(JNIEnv*, jobject) {
    return AudioEngine::instance().playhead();
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_toggleRecordSession(
        JNIEnv* env, jobject, jlong gen, jstring dir, jstring baseName,
        jlong countInFramesIfStopped, jlong frameLimit) {
    return AudioEngine::instance().toggleRecordSession(gen, toStdString(env, dir),
                                                       toStdString(env, baseName),
                                                       countInFramesIfStopped, frameLimit);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setTakeNote(JNIEnv* env, jobject, jstring note) {
    AudioEngine::instance().setTakeNote(toStdString(env, note));
}

// Frames, start, loop start, loop end, track, whether the take itself is whole.
JNIEXPORT jlongArray JNICALL Java_org_paw_app_Engine_recoverTake(JNIEnv* env, jobject, jstring journal, jstring out) {
    const RecoveredTake r = recoverTake(toStdString(env, journal), toStdString(env, out));
    const jlong vals[6] = {r.frames, r.start, r.loopStart, r.loopEnd, r.trackId, r.complete ? 1 : 0};
    jlongArray a = env->NewLongArray(6);
    env->SetLongArrayRegion(a, 0, 6, vals);
    return a;
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setPlayedDir(JNIEnv* env, jobject, jstring dir) {
    AudioEngine::instance().setPlayedDir(toStdString(env, dir));
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_lastRecordError(JNIEnv* env, jobject) {
    return env->NewStringUTF(AudioEngine::instance().lastRecordError().c_str());
}

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_finishRecordAsync(
        JNIEnv*, jobject, jboolean keepRolling) {
    return AudioEngine::instance().finishRecordAsync(keepRolling) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_finishRecordSync(
        JNIEnv*, jobject, jboolean keepRolling) {
    return AudioEngine::instance().finishRecordSync(keepRolling) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlongArray JNICALL Java_org_paw_app_Engine_recordResultLongs(JNIEnv* env, jobject) {
    const std::vector<int64_t> vals = AudioEngine::instance().recordResultLongs();
    jlongArray out = env->NewLongArray(static_cast<jsize>(vals.size()));
    env->SetLongArrayRegion(out, 0, static_cast<jsize>(vals.size()),
                            reinterpret_cast<const jlong*>(vals.data()));
    return out;
}

JNIEXPORT jobjectArray JNICALL Java_org_paw_app_Engine_recordResultPaths(JNIEnv* env, jobject) {
    const std::vector<std::string> paths = AudioEngine::instance().recordResultPaths();
    jclass stringClass = env->FindClass("java/lang/String");
    jobjectArray out =
            env->NewObjectArray(static_cast<jsize>(paths.size()), stringClass, nullptr);
    for (size_t i = 0; i < paths.size(); ++i) {
        jstring s = env->NewStringUTF(paths[i].c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

JNIEXPORT jlongArray JNICALL Java_org_paw_app_Engine_recordResultLoop(JNIEnv* env, jobject) {
    const std::vector<int64_t> v = AudioEngine::instance().recordResultLoop();
    jlongArray out = env->NewLongArray(2);
    env->SetLongArrayRegion(out, 0, 2, reinterpret_cast<const jlong*>(v.data()));
    return out;
}

// ---- Latency test ----

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_latencyTestStart(JNIEnv*, jobject) {
    return AudioEngine::instance().latencyTestStart() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_latencyTestState(JNIEnv*, jobject) {
    return AudioEngine::instance().latencyTestState();
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_latencyTestResult(JNIEnv*, jobject) {
    return AudioEngine::instance().latencyTestResult();
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_latencyTestCancel(JNIEnv*, jobject) {
    AudioEngine::instance().latencyTestCancel();
}

// Binary state seam: the poll fills caller-allocated arrays, so a tick costs
// no allocation on either side and never touches the engine's control mutex.
JNIEXPORT void JNICALL Java_org_paw_app_Engine_engineState(JNIEnv* env, jobject,
                                                               jlongArray dst) {
    if (!dst || env->GetArrayLength(dst) < AudioEngine::kStateSlots) return;
    int64_t buf[AudioEngine::kStateSlots];
    AudioEngine::instance().stateSnapshot(buf);
    env->SetLongArrayRegion(dst, 0, AudioEngine::kStateSlots,
                            reinterpret_cast<const jlong*>(buf));
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_engineMeters(JNIEnv* env, jobject,
                                                                jintArray ids,
                                                                jfloatArray peaks) {
    if (!ids || !peaks) return 0;
    constexpr int kSlots = AudioEngine::kMaxMeters + 1;  // + the master
    jsize cap = std::min(env->GetArrayLength(ids), env->GetArrayLength(peaks));
    if (cap > kSlots) cap = kSlots;
    int idBuf[kSlots];
    float peakBuf[kSlots];
    const int n = AudioEngine::instance().meterSnapshot(idBuf, peakBuf, cap);
    env->SetIntArrayRegion(ids, 0, n, reinterpret_cast<const jint*>(idBuf));
    env->SetFloatArrayRegion(peaks, 0, n, peakBuf);
    return n;
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_engineShutdown(JNIEnv*, jobject) {
    AudioEngine::instance().shutdown();
}

// ---- Peaks / file info ----

JNIEXPORT jshortArray JNICALL Java_org_paw_app_Engine_computePeaks(
        JNIEnv* env, jobject, jstring path, jint bucketFrames) {
    const std::vector<int16_t> peaks = computePeaks(toStdString(env, path), bucketFrames);
    jshortArray out = env->NewShortArray(static_cast<jsize>(peaks.size()));
    if (!peaks.empty()) {
        env->SetShortArrayRegion(out, 0, static_cast<jsize>(peaks.size()),
                                 reinterpret_cast<const jshort*>(peaks.data()));
    }
    return out;
}

JNIEXPORT jlongArray JNICALL Java_org_paw_app_Engine_wavInfo(JNIEnv* env, jobject,
                                                                 jstring path) {
    const WavInfo info = wavInfo(toStdString(env, path));
    const jlong vals[3] = {info.frames, info.channels, info.sampleRate};
    jlongArray out = env->NewLongArray(3);
    env->SetLongArrayRegion(out, 0, 3, vals);
    return out;
}

// ---- Clip edits ----

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_renderClip(
        JNIEnv* env, jobject, jstring inPath, jlong srcStart, jlong length, jstring outPath,
        jfloat semitones, jfloat stretch, jboolean natural, jboolean reversed, jboolean cleaned,
        jstring played) {
    ClipFx fx;
    fx.semitones = semitones;
    fx.stretch = stretch;
    fx.natural = natural == JNI_TRUE;
    fx.reversed = reversed == JNI_TRUE;
    fx.cleaned = cleaned == JNI_TRUE;
    fx.played = toStdString(env, played);
    return env->NewStringUTF(
            renderClipFx(toStdString(env, inPath), srcStart, length, toStdString(env, outPath), fx).c_str());
}

JNIEXPORT jfloat JNICALL Java_org_paw_app_Engine_clipPeak(JNIEnv* env, jobject, jstring path,
                                                          jlong srcStart, jlong length) {
    return clipPeak(toStdString(env, path), srcStart, length);
}

JNIEXPORT jfloat JNICALL Java_org_paw_app_Engine_voiceLevel(JNIEnv* env, jobject, jstring path,
                                                            jlong srcStart, jlong length) {
    return voiceLevel(toStdString(env, path), srcStart, length);
}

// A song as a whole (MixTone.h): {LUFS, sample peak dB, sides against the
// middle dB, 15 bands dB, then loudness and peak of every three seconds}.
// Empty when it can't be read or there is nothing in it to go by.
JNIEXPORT jfloatArray JNICALL Java_org_paw_app_Engine_listenTo(JNIEnv* env, jobject, jstring path, jobject cancel) {
    const jclass cls = env->GetObjectClass(cancel);
    const jmethodID get = env->GetMethodID(cls, "get", "()Z");
    const MixTone t = listenTo(toStdString(env, path), [&] { return env->CallBooleanMethod(cancel, get) == JNI_TRUE; });
    std::vector<float> v;
    if (t.error.empty()) {
        v = {t.lufs, t.peakDb, t.sideDb};
        v.insert(v.end(), t.bandDb.begin(), t.bandDb.end());
        for (const auto& s : t.stretches) { v.push_back(s.lufs); v.push_back(s.peakDb); }
    }
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(v.size()));
    if (out && !v.empty()) env->SetFloatArrayRegion(out, 0, static_cast<jsize>(v.size()), v.data());
    return out;
}

// {root 0..11, 1 = minor, A4 in Hz, how clear 0..1}; empty when no key is heard.
JNIEXPORT jfloatArray JNICALL Java_org_paw_app_Engine_findKey(JNIEnv* env, jobject, jstring path,
                                                              jlong srcStart, jlong length) {
    const KeyGuess g = findKey(toStdString(env, path), srcStart, length);
    jfloatArray out = env->NewFloatArray(g.found ? 4 : 0);
    if (out && g.found) {
        const float v[4] = {static_cast<float>(g.root), g.minor ? 1.0f : 0.0f, g.a4, g.clear};
        env->SetFloatArrayRegion(out, 0, 4, v);
    }
    return out;
}

// {BPM, how clear 0..1}; empty when there is no steady tempo.
JNIEXPORT jfloatArray JNICALL Java_org_paw_app_Engine_findTempo(JNIEnv* env, jobject, jstring path,
                                                                jlong srcStart, jlong length) {
    const TempoGuess g = findTempo(toStdString(env, path), srcStart, length);
    jfloatArray out = env->NewFloatArray(g.found ? 2 : 0);
    if (out && g.found) {
        const float v[2] = {g.bpm, g.clear};
        env->SetFloatArrayRegion(out, 0, 2, v);
    }
    return out;
}

// The curves of a recording (SoundMap.h), kMapValues numbers a hop, for
// [hops] hops from [firstHop] on; fewer at its end, none when it can't be read.
JNIEXPORT jfloatArray JNICALL Java_org_paw_app_Engine_soundMap(JNIEnv* env, jobject, jstring path,
                                                               jlong srcStart, jint hopFrames, jlong firstHop, jint hops) {
    const std::vector<float> v = soundMap(toStdString(env, path), srcStart, hopFrames, firstHop, hops);
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(v.size()));
    if (out && !v.empty()) env->SetFloatArrayRegion(out, 0, static_cast<jsize>(v.size()), v.data());
    return out;
}

// Where exactly to cut near each frame of the file; kinds are CutSpot.
JNIEXPORT jlongArray JNICALL Java_org_paw_app_Engine_cutSpots(JNIEnv* env, jobject, jstring path,
                                                              jlongArray frames, jintArray kinds) {
    std::vector<int32_t> what(kinds ? env->GetArrayLength(kinds) : 0);
    if (!what.empty()) env->GetIntArrayRegion(kinds, 0, static_cast<jsize>(what.size()), reinterpret_cast<jint*>(what.data()));
    const std::vector<int64_t> spots = cutSpots(toStdString(env, path), toLongVector(env, frames), what);
    jlongArray out = env->NewLongArray(static_cast<jsize>(spots.size()));
    if (out && !spots.empty()) env->SetLongArrayRegion(out, 0, static_cast<jsize>(spots.size()), reinterpret_cast<const jlong*>(spots.data()));
    return out;
}

// ---- Effects ----

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_scanEffects(JNIEnv* env, jobject,
                                                                  jstring dir) {
    EffectHost::instance().scan(toStdString(env, dir));
    return env->NewStringUTF(EffectHost::instance().catalogJson().c_str());
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setChain(
        JNIEnv* env, jobject, jlong gen, jint trackId, jint sampleRate, jobjectArray effectIds,
        jobjectArray controlValues, jbooleanArray bypasses, jfloatArray mixes) {
    const std::vector<std::string> ids = toStringVector(env, effectIds);
    EffectChain* chain = nullptr;
    if (!ids.empty()) {
        chain = EffectHost::instance().buildChain(ids, toFloatArrays(env, controlValues),
                                                  toBoolVector(env, bypasses),
                                                  toFloatVector(env, mixes),
                                                  sampleRate, 8192 /* engine kMaxBurst */);
    }
    // Ownership goes to the engine either way; a stale generation deletes it.
    AudioEngine::instance().setTrackChain(gen, trackId, chain);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setEffectParam(
        JNIEnv*, jobject, jlong gen, jint trackId, jint unitIdx, jint controlIdx, jfloat value) {
    AudioEngine::instance().setChainControl(gen, trackId, unitIdx, controlIdx, value);
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_setEffectUnitState(
        JNIEnv*, jobject, jlong gen, jint trackId, jint unitIdx, jboolean bypass, jfloat mix) {
    AudioEngine::instance().setChainUnitState(gen, trackId, unitIdx, bypass, mix);
}

JNIEXPORT jfloat JNICALL Java_org_paw_app_Engine_effectReadout(JNIEnv*, jobject, jint trackId,
                                                               jint unitIdx, jint which) {
    return AudioEngine::instance().chainReadout(trackId, unitIdx, which);
}

JNIEXPORT jboolean JNICALL Java_org_paw_app_Engine_effectScope(JNIEnv* env, jobject, jint trackId,
                                                               jint unitIdx, jfloatArray out) {
    const jsize n = env->GetArrayLength(out);
    std::vector<float> seen(static_cast<size_t>(n));
    if (!AudioEngine::instance().chainScope(trackId, unitIdx, seen.data(), static_cast<unsigned>(n))) return JNI_FALSE;
    env->SetFloatArrayRegion(out, 0, n, seen.data());
    return JNI_TRUE;
}

// ---- Mixdown ----

JNIEXPORT void JNICALL Java_org_paw_app_Engine_mixdownBegin(JNIEnv*, jobject) {
    gMixCancel.store(false, std::memory_order_relaxed);
    gMixPermille.store(0, std::memory_order_relaxed);
    gMixTracks.clear();
    gMixMaster = MixdownTrack{};
    gMixBank = SampleBank{};
    gMixHits = HitList{};
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_mixdownSetSampler(
        JNIEnv* env, jobject, jintArray trackIds, jobjectArray paths, jlongArray srcStarts,
        jlongArray lengths, jfloatArray shapes, jlongArray hitFrames, jintArray hitSamples, jfloatArray hitVelocities, jintArray hitHeld) {
    jint loaded = 0;
    gMixBank = std::move(*loadBank(env, trackIds, paths, srcStarts, lengths, shapes, &loaded));
    gMixHits = std::move(*toHits(env, hitFrames, hitSamples, hitVelocities, hitHeld, 0));
}

JNIEXPORT void JNICALL Java_org_paw_app_Engine_mixdownAddTrack(
        JNIEnv* env, jobject, jint trackId, jboolean isMaster, jfloat gain, jfloat pan, jboolean mute,
        jboolean solo, jobjectArray paths, jlongArray srcStarts, jlongArray lengths,
        jlongArray timelineStarts, jlongArray fadeIns, jlongArray fadeOuts,
        jfloatArray clipGains, jobjectArray effectIds, jobjectArray controlValues,
        jbooleanArray effectBypasses, jfloatArray effectMixes, jstring name, jint voice, jintArray words) {
    MixdownTrack t;
    t.routing = toRouting(env, words);
    t.id = trackId;
    t.gain = gain;
    t.pan = pan;
    t.mute = mute;
    t.solo = solo;
    t.clips = toClips(env, paths, srcStarts, lengths, timelineStarts, fadeIns, fadeOuts, clipGains);
    t.name = toStdString(env, name);
    t.voice = static_cast<MixdownTrack::Voice>(std::clamp<int>(voice, 0, 2));
    t.effectIds = toStringVector(env, effectIds);
    t.effectValues = toFloatArrays(env, controlValues);
    t.effectBypasses = toBoolVector(env, effectBypasses);
    t.effectMixes = toFloatVector(env, effectMixes);
    if (isMaster) gMixMaster = std::move(t);
    else gMixTracks.push_back(std::move(t));
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_mixdownRun(
        JNIEnv* env, jobject, jint sampleRate, jstring outPath, jint bits, jlong exactFrames) {
    MixdownOptions options;
    options.format = bits == 32   ? WavWriter::Format::Float32
                     : bits == 24 ? WavWriter::Format::I24Packed
                                  : WavWriter::Format::I16;
    options.exactFrames = exactFrames;
    options.cancelled = [] { return gMixCancel.load(std::memory_order_relaxed); };
    options.progress = [](float f) {
        gMixPermille.store(static_cast<int>(f * 1000.0f), std::memory_order_relaxed);
    };
    const std::string err = renderMixdown(gMixTracks, gMixMaster, gMixBank, gMixHits, sampleRate,
                                          toStdString(env, outPath), options);
    gMixTracks.clear();
    gMixBank = SampleBank{};
    gMixHits = HitList{};
    return env->NewStringUTF(err.c_str());
}

// Any thread, while mixdownRun is blocking another.
JNIEXPORT void JNICALL Java_org_paw_app_Engine_mixdownCancel(JNIEnv*, jobject) {
    gMixCancel.store(true, std::memory_order_relaxed);
}

JNIEXPORT jint JNICALL Java_org_paw_app_Engine_mixdownPermille(JNIEnv*, jobject) {
    return gMixPermille.load(std::memory_order_relaxed);
}

JNIEXPORT jstring JNICALL Java_org_paw_app_Engine_mixdownMeasure(
        JNIEnv* env, jobject, jint sampleRate, jobject cancelFlag) {
    jclass cls = env->GetObjectClass(cancelFlag);
    jmethodID get = env->GetMethodID(cls, "get", "()Z");
    // Called once per offline chunk, never from the real-time callback.
    const auto measurement = measureMixdown(gMixTracks, gMixMaster, gMixBank, gMixHits, sampleRate,
        [&]() { return !get || env->CallBooleanMethod(cancelFlag, get) == JNI_TRUE; });
    env->DeleteLocalRef(cls);
    gMixTracks.clear();
    gMixMaster = MixdownTrack{};
    gMixBank = SampleBank{};
    gMixHits = HitList{};
    return env->NewStringUTF(measurement.toJson().c_str());
}

}  // extern "C"
