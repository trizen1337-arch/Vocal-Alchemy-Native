// Between the page and the app's JNI bridge: Java objects for the page to make
// and read, the audio worklet's way in, and threads for the calls that take a
// while. jobs.inc is generated from Engine.kt (gen.mjs).
#include <emscripten.h>
#include <emscripten/threading.h>
#include <jni.h>
#include <oboe/Oboe.h>
#include <pthread.h>

#include <condition_variable>
#include <deque>
#include <mutex>
#include <set>
#include <thread>

#define PAGE extern "C" EMSCRIPTEN_KEEPALIVE

static JNIEnv gEnv;
PAGE JNIEnv* web_env() { return &gEnv; }

// ---- Java objects ----

PAGE jobject web_string(const char* s) { return gEnv.NewStringUTF(s); }
PAGE const char* web_string_chars(jstring s) { return s->v.c_str(); }
// kind: Z, S, I, J, F or L for an array of objects.
PAGE jarray web_array(int kind, int n) {
    switch (kind) {
        case 'Z': return JNIEnv::made<_jbooleanArray>(n);
        case 'S': return JNIEnv::made<_jshortArray>(n);
        case 'I': return JNIEnv::made<_jintArray>(n);
        case 'J': return JNIEnv::made<_jlongArray>(n);
        case 'F': return JNIEnv::made<_jfloatArray>(n);
        default: return JNIEnv::made<_jobjectArray>(n);
    }
}
PAGE int web_length(jarray a) { return a->size(); }
PAGE void* web_data(jarray a) { return a->data(); }
PAGE jobject web_flag(int set) { auto* f = new JavaFlag; f->set = set; return f; }
PAGE void web_flag_set(JavaFlag* f, int set) { __atomic_store_n(&f->set, set, __ATOMIC_RELAXED); }
PAGE void web_free(jobject o) { delete o; }

// ---- the sound card ----

PAGE void web_sound(int rate, int inChannels, float outMs, float inMs) {
    using oboe::WebSound;
    WebSound::rate = rate;
    WebSound::inChannels = inChannels;
    WebSound::outMs = outMs;
    WebSound::inMs = inMs;
    WebSound::lost = false;
}
PAGE void web_sound_latency(float outMs) { oboe::WebSound::outMs = outMs; }
PAGE void web_sound_lost() { oboe::WebSound::lost = true; }

// The worklet's thread: a block of its own to live in, made on the page.
constexpr int kStack = 512 * 1024;
struct Worklet {
    float in[2][128], out[2][128], mixed[256];
};
PAGE Worklet* web_worklet_buffers() { static Worklet w; return &w; }
PAGE void* web_worklet_stack() {
    static void* top = static_cast<char*>(aligned_alloc(16, kStack)) + kStack;
    return top;
}
PAGE int web_worklet_stack_size() { return kStack; }
// musl's own idea of a thread, enough for pthread_self and errno to have a place.
PAGE void* web_worklet_self() {
    static void* self = [] {
        auto* p = static_cast<char*>(calloc(1, 512));
        *reinterpret_cast<void**>(p) = p;
        return static_cast<void*>(p);
    }();
    return self;
}
PAGE void web_audio_missed(int times) { oboe::WebSound::missed.fetch_add(times, std::memory_order_relaxed); }
PAGE void web_audio_process(int inChannels) {
    using oboe::AudioStream;
    Worklet& w = *web_worklet_buffers();
    AudioStream::busy.store(true);
    AudioStream* out = AudioStream::speaker.load();
    if (out && out->cb) {
        if (AudioStream* in = AudioStream::microphone.load(); in && inChannels > 0) {
            const float* chans[2] = {w.in[0], w.in[inChannels > 1 ? 1 : 0]};
            in->put(chans, inChannels, 128);
        }
        out->cb->onAudioReady(out, w.mixed, 128);
        for (int i = 0; i < 128; ++i) { w.out[0][i] = w.mixed[2 * i]; w.out[1][i] = w.mixed[2 * i + 1]; }
    } else {
        for (auto& c : w.out) for (float& x : c) x = 0.0f;
    }
    AudioStream::busy.store(false);
}

// ---- calls that take a while ----

union Slot { int64_t j; double d; jobject o; };
struct Job { int id, what; Slot* args; };

namespace {
std::mutex gJobs;
std::condition_variable gMore;
std::deque<Job> gTodo;
std::set<int> gDone;
int gIdle = 0, gThreads = 0;
constexpr int kMostThreads = 3;

#include "jobs.inc"

void work() {
    for (;;) {
        Job j;
        {
            std::unique_lock<std::mutex> l(gJobs);
            ++gIdle;
            gMore.wait(l, [] { return !gTodo.empty(); });
            --gIdle;
            j = gTodo.front();
            gTodo.pop_front();
        }
        run(j.what, j.args);
        std::lock_guard<std::mutex> l(gJobs);
        gDone.insert(j.id);
    }
}
}  // namespace

// args[0] takes the result.
PAGE void web_job(int id, int what, Slot* args) {
    std::lock_guard<std::mutex> l(gJobs);
    gTodo.push_back({id, what, args});
    if (static_cast<int>(gTodo.size()) > gIdle && gThreads < kMostThreads) { ++gThreads; std::thread(work).detach(); }
    gMore.notify_one();
}
PAGE int web_job_done(int id) { std::lock_guard<std::mutex> l(gJobs); return gDone.erase(id) > 0; }

#include "DesktopFx.h"
namespace df = DesktopFx;
PAGE int vst_attach(int i, int track, int rate, int latency) {
    auto& s = df::slots[i];
    if (s.track != df::empty || df::readers || df::find(track)) return 0;
    s.live.~LiveInsert();
    new (&s.live) LiveInsert();
    if (!s.live.prepare(df::buffers, latency, 0)) return -1;
    s.rate = rate; s.latency = latency; s.bypass = false; s.misses = 0;
    s.track = track;
    ++df::revision;
    return 1;
}
PAGE void vst_toggle(int i, int mode) {
    if (mode < 0) df::slots[i].track = df::empty;
    else df::slots[i].bypass = mode != 0;
    ++df::revision;
}
PAGE int vst_misses(int i) { return df::slots[i].misses.exchange(0); }
PAGE void* vst_packet(int i) { return &df::slots[i].packet; }
PAGE int vst_pull(int i) { auto& s = df::slots[i]; return s.live.take(s.packet); }
PAGE void vst_push(int i) { auto& s = df::slots[i]; s.live.returnProcessed(s.packet); }
static int staged[8197];
PAGE int* vst_job() {
    auto& j = df::job;
    int expected = 1;
    if (!j.phase.compare_exchange_strong(expected, -1)) return nullptr;
    staged[0] = j.ticket; staged[1] = j.slot; staged[2] = j.frames; staged[3] = j.first; staged[4] = j.at;
    std::memcpy(staged + 5, j.data, j.frames * 8);
    j.phase = 2;
    return staged;
}
PAGE void vst_done(int ticket, int ok) {
    auto& j = df::job;
    int expected = 2;
    if (!j.phase.compare_exchange_strong(expected, -1)) return;
    if (j.ticket != ticket) { j.phase = 2; return; }
    if (ok) std::memcpy(j.data, staged + 5, j.frames * 8);
    j.phase = ok ? 3 : 4;
}
