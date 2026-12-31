#pragma once

#include <oboe/Oboe.h>

#include <array>
#include <atomic>
#include <condition_variable>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "AudioDiagnostics.h"
#include "InputCalibrationCapture.h"
#include "HoldBack.h"
#include "LatencyProbe.h"
#include "LiveSource.h"
#include "PeakGuard.h"
#include "MonitorFifo.h"
#include "MixGraph.h"
#include "RingBuffer.h"
#include "RtCheck.h"
#include "Sampler.h"
#include "ScratchDeck.h"
#include "Timeline.h"
#include "WavFile.h"

class EffectChain;

// The persistent recorder engine.
//
// Threads and their contracts:
//  - Audio callback (real-time): mixes per-track rings to the output, captures
//    input to the record ring. Never allocates, locks, frees, or does I/O; it
//    reads params from atomics and never frees graph memory it stops using. Its
//    one piece of setup is the FPU flush-to-zero mode, set on its first burst
//    because that mode is per-thread. onAudioReady is the whole thread:
//    captureInput, adoptSeek, mixTracks, applyFaderPanMeter and advancePlayhead
//    are its private steps, called from nowhere else, and the RT scope claimed
//    at the top of the burst covers all of them.
//  - Disk thread: renders clips from take files into per-track SPSC rings,
//    ahead of the playhead. Owns all playback file reads, and frees the
//    retired graph memory the control thread hands it.
//  - Record thread: drains the record ring to per-take WAV writers, then
//    finalizes them and publishes the result the UI collects.
//  - Control thread(s) (JNI calls): edit the track registry and clip lists
//    under mControlMutex; structural swaps use an atomic pointer plus
//    deferred reclamation (see below). No control path ever sleeps while
//    holding mControlMutex; the 30 Hz UI poll and the disk thread take it too.
//
// Debug builds check the contract instead of trusting it (RtCheck.h, compiled
// out under NDEBUG): PAW_ASSERT_RT() claims the callback thread on its first
// burst, PAW_ASSERT_CONTROL() asserts that every control entry point and both
// polls are *not* on it, and PAW_RT_SCOPE() makes any allocation or free
// reached from the callback abort. The buffers the callback reads are
// fixed-capacity std::arrays rather than vectors, so rewriting one (rebuilding
// the click on a tempo change, say) cannot reallocate storage under the
// callback: it can only overwrite in place, which is why openStreams does that
// with the streams stopped.
//
// Song scope: the engine is a process singleton that outlives song switches
// (rotation depends on it), so everything song-scoped hangs off a generation.
// openSong(gen) wipes the registry, the master, the loop, the metronome and
// the transport and adopts gen; every song-scoped mutating entry point carries
// the caller's generation and is dropped, counted (kStDroppedCalls) and logged
// once per generation when it does not match, so one song's stragglers (an
// effects scan finishing after the user backed out, say) cannot land in the
// next song's engine.
//
// Deferred reclamation: a TrackArray, EffectChain or TrackRT the callback may
// still be reading is published-away first, then parked on mRetired (under
// mControlMutex) together with the tick it was retired at. The disk thread
// frees an entry once mTicks >= tick + 2 (two callback bursts have *started*
// since the swap, so the burst that could still hold the old pointer has
// finished), or immediately once mStreamsOpen is false, which is only set
// after the output stream has been stopped (or closed under us on device
// loss), i.e. with no callback in flight. closeStreams and shutdown drain the
// list once the callback is provably gone.
//
// Idle: both service threads park on a condition variable (mDiskCv/mRecCv,
// mControlMutex, 500 ms fallback) when there is nothing to do, and every
// control path that creates work sets mDiskWake/mRecWake under mControlMutex
// and notifies, so no wakeup can be lost. The audio callback never signals
// them: that would mean a mutex and a syscall on the real-time thread. While
// the transport rolls or a take drains, the loops keep their 2 ms cadence.
//
// Seek/flush protocol: control bumps mSeekGen with mPendingSeek set. The
// callback, seeing a new generation, adopts the pending position and stops
// popping rings until mPrimedGen catches up. With the callback out of the way,
// the disk thread flushes the rings (consumer handoff), re-renders from the new
// position, then publishes mPrimedGen = generation.
//
// No hard cuts: whatever starts, stops, jumps or is swapped while it sounds
// does so under a few milliseconds of fade, and all of it is the callback's
// own work (tools/clean_sanity.cpp listens for every case).
//  - Transport: before a stop or a jump the callback looks at the next frames
//    of each ring (peek, so a stop loses nothing) and plays them fading out;
//    what starts fades in. mWasRolling, keepTails(), TrackRT::tail.
//  - Effect chains: the old one plays on while the new one hears the same
//    sound unheard, then one is faded into the other. Until then the callback
//    holds the old chain (EffectChain::held) and the retire list keeps it.
//  - Streams: before they are closed the output is faded to nothing
//    (hush()), and it comes up from nothing when they open. A microphone that
//    was just opened isn't heard, and no take begins, until mSettleLeft has
//    run out: what a plug and its converter do in the first moment is no sound.
class AudioEngine : public oboe::AudioStreamDataCallback,
                    public oboe::AudioStreamErrorCallback {
public:
    static AudioEngine& instance();

    static constexpr int kTransportStopped = 0;
    static constexpr int kTransportPlaying = 1;
    static constexpr int kTransportRecording = 2;

    // Scalar state snapshot layout. Kotlin mirrors these indices (Engine.kt);
    // the poll fills a caller-allocated long[] with no lock and no allocation.
    static constexpr int kStTransport = 0;
    static constexpr int kStPlayhead = 1;
    static constexpr int kStCountdown = 2;
    static constexpr int kStRecStartFrame = 3;
    static constexpr int kStRecFrames = 4;
    static constexpr int kStRecording = 5;
    static constexpr int kStRecPending = 6;
    static constexpr int kStOutputOpen = 7;
    static constexpr int kStInputOpen = 8;
    static constexpr int kStDeviceLost = 9;
    static constexpr int kStInChannels = 10;
    static constexpr int kStInDeviceId = 11;
    static constexpr int kStSampleRate = 12;
    static constexpr int kStRecResultReady = 13;
    // Cumulative count of song-scoped calls dropped on a generation mismatch.
    // Zero in a healthy run; a rising number means a controller has outlived
    // its song.
    static constexpr int kStDroppedCalls = 14;
    // Distinct take paths the disk thread currently cannot open, counted over
    // the clip lists the open song references; a missing take plays as silence.
    // Drops back to zero on its own if the file reappears (the renderer's
    // failure cache is dropped on every generation the disk thread adopts).
    static constexpr int kStMissingTakes = 15;
    // Where a pattern preview is, in frames into its loop; -1 when none plays.
    static constexpr int kStPreviewPos = 16;
    // Audio health since the streams last opened. kStXRuns counts the dropouts
    // the device itself reports (output and input together); kStOutputBuffer is
    // the speaker buffer in frames, which grows a burst after each dropout. The
    // monitor slots say how hearing yourself is doing: times the cushion ran
    // dry, times excess delay was skipped, the cushion in frames, and the
    // frames waiting in it right now (the monitor's own share of the delay).
    static constexpr int kStXRuns = 17;
    static constexpr int kStOutputBuffer = 18;
    static constexpr int kStMonitorUnderruns = 19;
    static constexpr int kStMonitorSkips = 20;
    static constexpr int kStMonitorCushion = 21;
    static constexpr int kStMonitorFill = 22;
    // Why the last take stopped: kRecEndAsked (punch-out, stop, focus loss,
    // teardown) or kRecEndRoute (the audio device changed under it: a route
    // reopened, or the stream was lost). Reset when a take starts.
    static constexpr int kStRecEndReason = 23;
    // Frames at the end of the running take, or of the last one, that hold
    // nothing at all. A microphone in a room is never exactly zero: this is
    // what Android hands an app whose microphone a call has taken.
    static constexpr int kStRecSilent = 24;
    // How much of the speaker buffer is more than the two bursts that every
    // remembered delay was measured with. The delay is longer by as much.
    static constexpr int kStOutputExtra = 25;
    static constexpr int kStInputXRunsAvailable = 26;
    static constexpr int kStateSlots = 27;

    static constexpr int kRecEndAsked = 0;
    static constexpr int kRecEndRoute = 1;

    // Meter slots the callback publishes each burst, plus one for the master.
    static constexpr int kMaxMeters = 64;

    // Input modes (which interface channels feed an armed track).
    static constexpr int kInputNone = 0;
    static constexpr int kInputCh1 = 1;
    static constexpr int kInputCh2 = 2;
    static constexpr int kInputStereo = 3;

    // What toggleRecordSession did. Kotlin mirrors these (Engine.kt).
    static constexpr int kRecToggleError = 0;    // nothing happened; see lastRecordError()
    static constexpr int kRecToggleStarted = 1;  // capture is running
    static constexpr int kRecToggleStopped = 2;  // punched out; the take lands via the poll
    static constexpr int kRecToggleDropped = 3;  // stale generation, ignored

    // Streams. outputDeviceId 0 = system default; inputDeviceId 0 = no input.
    // builtinMic selects the Camcorder input preset (platform gain for the
    // phone's own mic) instead of Unprocessed (bit-perfect, interfaces).
    // Stops the transport. Returns "" on success.
    std::string openStreams(int inputDeviceId, int outputDeviceId, int sampleRate,
                            bool builtinMic);
    std::string openDemandStreams(int inputDeviceId, int outputDeviceId, int sampleRate, bool builtinMic);
    void releaseIdleInput();
    void closeStreams();
    void setAudioDiagnostics(bool enabled);
    std::string audioDiagnostics();
    float inputCalibrationPeak() const {
        if (!mInputOpen.load(std::memory_order_acquire) || mDeviceLost.load(std::memory_order_acquire)) return 0;
        return std::max(mInPeak[0].load(std::memory_order_relaxed), mInPeak[1].load(std::memory_order_relaxed));
    }
    std::string beginInputCalibration(bool quiet);
    std::string inputCalibrationStatus();
    std::string finishInputCalibration(uint64_t version);
    void cancelInputCalibration();
    bool calibrationInputLost(uint64_t version) const {
        return version && mCalibrationLostVersion.load(std::memory_order_acquire) == version;
    }
    uint64_t inputCalibrationVersion() const { return mCalibrationVersion.load(std::memory_order_acquire); }

    // Round-trip latency of the currently open route, in frames, or -1 while
    // the streams cannot report one. Bluetooth output runs 15-30x the USB
    // figure, so the loopback-measured constant cannot cover every route.
    int routeLatencyFrames();
    int outputLatencyFrames();  // the output half of it alone
    // How far behind the playhead the song leaves the engine, in frames: some
    // effects need a moment, and everything else waits for the slowest track
    // so that the song stays together. A take sung to it is that late too.
    int songLateFrames();

    // Linear gain on what is heard and metered from the input. Takes are
    // never touched by it: they land on disk exactly as the stream delivers
    // them, and the controller puts the same boost on the clip instead, so a
    // loud bar cannot be clipped into the recording.
    void setInputGain(float gain) {
        PAW_ASSERT_CONTROL();
        mInputGain.store(gain, std::memory_order_relaxed);
    }

    // Opens a song generation, resetting everything song-scoped in one place:
    // the registry (clips, rings, open take readers), the master's params and
    // chain, the loop, the metronome, the transport and the playhead. Streams
    // stay open: the engine and its streams outlive song switches, which is
    // what rotation rests on. A recording still running is punched out first
    // (its take finalizes normally and stays on disk).
    void openSong(int64_t gen);

    // Song-scoped mutations. Each carries the caller's generation and is
    // dropped if the engine has since opened another song. trackId -1 = master
    // (params and chain only).
    void syncTrackClips(int64_t gen, int trackId, std::vector<ClipRef> clips);
    void removeTrack(int64_t gen, int trackId);
    void setTrackParams(int64_t gen, int trackId, float gain, float pan, bool mute, bool solo,
                        bool armed, int inputMode, bool monitor);
    // Publishes a complete routing/automation snapshot without re-priming disk audio.
    void setRouting(int64_t gen, int trackId, Routing routing);
    // Marks a track as a voice; see EffectChain::process.
    void setTrackVoice(int64_t gen, int trackId, bool voice);
    // Takes ownership either way: a chain arriving for a stale generation is
    // deleted rather than installed.
    void setTrackChain(int64_t gen, int trackId, EffectChain* chain);
    void setChainControl(int64_t gen, int trackId, int unitIdx, int controlIdx, float value);
    // Where takes started from now on also keep what was played during them, as
    // "<base>.wav"; "" for nowhere. It runs from the take's first frame.
    void setPlayedDir(const std::string& dir);
    // Goes into the journal of the takes that start from now on, for whoever recovers one.
    void setTakeNote(const std::string& note);
    // A source that is mixed into [trackId] from now on, for the life of the
    // process: it must outlive the engine. The track may change at any time.
    void setLiveSource(LiveSource* source) { mLive.store(source, std::memory_order_release); }
    void setLiveTrack(int trackId) { mLiveTrack.store(trackId, std::memory_order_relaxed); }
    // Plays from stopped after [countInFrames] of clicks. False when it wasn't
    // stopped.
    bool transportPlayAfter(int64_t countInFrames);
    // What an effect on a track says back (EffectChain::readout).
    float chainReadout(int trackId, int unitIdx, int which);
    // The last frames out of one, for a picture (EffectChain::scope).
    bool chainScope(int trackId, int unitIdx, float* out, unsigned n);
    void setChainUnitState(int64_t gen, int trackId, int unitIdx, bool bypass, float mix);

    // Sampler. setSamples installs the song's samples, already read into
    // memory by the caller (which keeps that file I/O off the control lock);
    // a stale generation's bank is deleted rather than installed. Voices
    // sounding from the old bank stop.
    void setSamples(int64_t gen, std::unique_ptr<SampleBank> bank);
    // Starts sample index on the next burst, with or without the transport.
    // Lock-free; one producer only, which is the UI thread. A full queue
    // drops the touch rather than block.
    // velocity below 0 lets go of a sound that is held.
    void triggerSample(int index, float velocity);
    // The record a finger turns: see ScratchDeck. The same thread as the pads.
    void deck(int what, int index, float a, float b);
    int64_t deckPlace() const { return mDeck.place(); }
    bool deckTurning() const { return mDeck.turning(); }
    // The song's programmed hits in timeline frames, played while the
    // transport rolls. Replaces the previous list; nullptr clears it.
    void setHits(int64_t gen, std::unique_ptr<HitList> hits);
    // A pattern looping on its own while the transport is stopped, so a beat
    // can be built without playing the song. Replacing a running preview
    // keeps its position (modulo the new length), so editing while it plays
    // never restarts it; nullptr stops it.
    void setPreview(int64_t gen, std::unique_ptr<HitList> preview);

    // Transport. Total and idempotent commands that decide under the engine's
    // own lock and report what happened, so no caller has to branch on a copy
    // of the state that is up to a poll interval old.
    // playPause: plays from stopped, else stops (punching out a live take on
    // the way, exactly as stopAll does). Returns the resulting transport state.
    int transportPlayPause();
    // Stops the transport and, if a record session is live, flips capture off
    // through the finishRecordAsync path.
    void transportStopAll();
    // Refused while a take is being captured or finalized.
    void seek(int64_t frame);
    int64_t playhead() const { return mPlayhead.load(std::memory_order_relaxed); }

    // Metronome: a click on the beat grid (timeline frame 0 = beat 1),
    // rendered post-master so the mix faders never swallow it.
    void setMetronome(int64_t gen, bool enabled, float bpm, int beatsPerBar);

    // Loop region. The disk thread renders across the wrap so playback loops
    // with no re-prime stall at the boundary; changing the region mid-play
    // re-anchors (one normal seek stall). A take started with the loop on and
    // the playhead before its end records in cycles: playback keeps wrapping
    // while capture runs on as one continuous file, and recordResultLoop()
    // tells the controller where to cut it into passes. The region is locked
    // while any take is live, because moving it would break that arithmetic;
    // the controller re-syncs it when the take is collected.
    void setLoop(int64_t gen, bool enabled, int64_t startFrame, int64_t endFrame);

    // Record button, punch-in and punch-out in one atomic decision: under
    // mControlMutex, either a live session is flipped off (kRecToggleStopped)
    // or capture starts with one take per armed track under
    // dir/<baseName>_t<trackId>.wav (kRecToggleStarted). Take files are created
    // only on the starting branch, under the same lock that decided to start.
    // countInFramesIfStopped applies only when the transport was stopped: a
    // punch-in mid-play must not freeze the transport under the musician.
    // kRecToggleError leaves a message in lastRecordError().
    int toggleRecordSession(int64_t gen, const std::string& dir, const std::string& baseName,
                            int64_t countInFramesIfStopped, int64_t frameLimit = 0);
    std::string lastRecordError();

    // Result contract. finishRecordAsync flips capture off, sets the transport
    // per keepRolling and returns at once, never waiting on the record thread,
    // so an interactive punch-out costs one JNI call. The record thread drains
    // the tail, finalizes the writers, parks the result and raises
    // kStRecResultReady in the state snapshot; the caller's poll sees the flag
    // and collects. Nothing else has to be called for the result to appear: a
    // device loss mid-record takes the same path, because the error callback
    // stops capture and the record thread finishes on its own. Returns false
    // when no session is pending.
    bool finishRecordAsync(bool keepRolling);
    // Teardown only (the app is closing the song and must place the take
    // before its last save): as finishRecordAsync, then waits up to ~2 s for
    // the result. Never call it from an interactive path. Returns true if a
    // result is ready to collect.
    bool finishRecordSync(bool keepRolling);

    // [startFrame, dropped, ioOk, takeCount, then trackId/frames per take].
    // Timeline starts are uncompensated: the caller applies the measured
    // latency constant. Paths come back in take order.
    // Reading the longs consumes kStRecResultReady: an empty header comes back
    // if no fresh result is parked, so the same takes can never be collected
    // twice. The paths stay readable until the next take starts, so fetch them
    // in either order.
    std::vector<int64_t> recordResultLongs();
    std::vector<std::string> recordResultPaths();
    // [loopStart, loopEnd) the last take was recorded over in cycles, or
    // [-1, -1] for an ordinary linear take. Valid as long as the paths are.
    std::vector<int64_t> recordResultLoop();

    // Round-trip timing test: plays a few short chirps and finds them in the
    // input. Needs open streams and a stopped transport.
    // State: 0 idle, 1 running, 2 finished (result ready).
    bool latencyTestStart();
    int latencyTestState() const { return mProbe.state(); }
    // Measured round trip in frames, or -1 when the chirps were not heard
    // clearly. Heavy: call it off the UI thread.
    int latencyTestResult() { return mProbe.analyze(); }
    void latencyTestCancel() { mProbe.cancel(); }

    // Lock-free polls. stateSnapshot fills kStateSlots entries; meterSnapshot
    // fills up to cap (id, peak) pairs from the array the callback publishes
    // and appends the master as id -1. Neither takes mControlMutex.
    void stateSnapshot(int64_t* out);
    int meterSnapshot(int* ids, float* peaks, int cap);
    void shutdown();

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData,
                                          int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    static constexpr int kEngineRate = 48000;
    static constexpr int kMaxBurst = 8192;          // frames the callback can process
    static constexpr int kChunkFrames = 4096;       // disk render chunk
    static constexpr size_t kRingBytes = 1u << 18;  // 32768 stereo float frames
    // Playback starts once every track holds this much: two chunks, ~170 ms.
    // Filling the whole 682 ms ring first would make every seek and clip edit
    // an audible gap; the disk thread tops the rings up afterwards.
    static constexpr size_t kMinPrimeBytes = sizeof(float) * 2 * kChunkFrames * 2;
    static constexpr float kSmooth = 0.00416f;  // ~5 ms one-pole at 48 kHz
    static constexpr int kFadeOut = 240;        // what is cut off goes in 5 ms at most
    static constexpr int kFadeIn = 96;          // and what starts comes in 2, to keep its attack
    static constexpr int kHush = 480;           // the whole output, around a change of streams
    static constexpr int kSettle = 9600;        // 200 ms from opening a microphone to believing it
    static constexpr int kSwapWarm = 1024;      // frames a new chain hears before it is heard
    static constexpr int kSwapFade = 480;
    static constexpr uint64_t kHeldTicks = 4096;  // no swap takes this many bursts
    // Speaker buffer, in frames. Somebody who hears themselves needs it short;
    // who only plays or records to the song doesn't notice 16 ms, and a busy
    // phone is allowed to be late that long before it is heard as a click.
    static constexpr int kBufferLive = 240;
    static constexpr int kBufferCalm = 768;
    static constexpr int kMostExtraBursts = 8;
    static constexpr int kPlayedByHand = kEngineRate * 10;
    static constexpr int kDrainWaitMs = 20;      // between looks at rings that are full
    static constexpr int kIdleWaitMs = 500;      // service-thread CV fallback
    static constexpr int kFinishDrainMs = 2000;  // teardown-only record drain
    // Compile-time maxima for the callback-visible buffers. The engine is
    // opened at 48 kHz with this hardware (see docs/engineering.md); a higher
    // rate would only shorten the click, never overrun it.
    static constexpr int kEngineSampleRate = 48000;
    static constexpr int kMaxClickFrames = kEngineSampleRate * 3 / 100;  // 30 ms
    static constexpr int kInBufFrames = 4096;    // frames read from the input per burst
    static constexpr int kMaxInFrameBytes = 8;   // 2 channels x 4 bytes, the widest input frame
    // Draining the input backlog after open: at most this many reads in total,
    // and at most this many inside any one callback. All 64 in the first burst
    // is up to a quarter-second of memcpy inside one deadline.
    static constexpr int kMaxDrainReads = 64;
    static constexpr int kDrainReadsPerBurst = 4;

    struct TrackRT {
        explicit TrackRT(int trackId, bool withRing);
        ~TrackRT();

        const int id;
        // Control-side, guarded by mControlMutex.
        std::vector<ClipRef> clips;
        std::shared_ptr<const Routing> routing = std::make_shared<Routing>();
        // Params, written by control, read by callback.
        std::atomic<float> gain{1.0f};
        std::atomic<float> pan{0.0f};  // -1..1 stereo balance
        std::atomic<bool> mute{false};
        std::atomic<bool> solo{false};
        std::atomic<bool> armed{false};
        std::atomic<bool> monitor{false};  // software pass-through when armed
        std::atomic<bool> voice{false};    // what makes room for voices listens to it
        std::atomic<int> inputMode{kInputCh1};
        std::atomic<EffectChain*> chain{nullptr};
        // Playback ring: dry interleaved stereo float, disk thread -> callback.
        std::unique_ptr<RingBuffer> ring;
        // Callback-owned.
        std::vector<float> scratch;
        // Keeps what the song plays on this track in step with the track whose
        // effects take longest. What comes in live goes straight through.
        HoldBack hold;
        EffectChain* nowChain = nullptr;  // the one that runs; null for none
        // While one chain gives way to another.
        EffectChain* oldChain = nullptr;
        bool swapping = false;
        bool newHere = true;  // nothing has run yet: the first chain needs no fade
        int swapAt = 0, swapWarm = 0;
        // What was about to be played when the song was stopped or moved.
        std::array<float, static_cast<size_t>(kFadeOut) * 2> tail{};
        int tailFrames = 0;
        // Frames of silence played in place of a ring that ran dry: as many
        // are passed over when it fills, or the track would stay late.
        int64_t owed = 0;
        float hearGate = 0.0f;  // hearing yourself, gliding between off and on
        int hearMode = kInputCh1;
        MixGraph::Fader fader;
        float smoothL = 0.0f, smoothR = 0.0f;  // master
        // 1 normally, gliding to 0 while a take is being captured on this
        // track, so the performer never hears the old take under the new one.
        float ownGate = 1.0f;
        // Disk-thread-owned.
        int64_t renderPos = 0;
    };

    struct TrackArray {
        std::vector<TrackRT*> tracks;
        MixGraph graph;  // same order, owns the routing snapshots for this array
    };

    struct RecordTarget {
        int trackId = 0;
        int mode = kInputCh1;
        std::string path;
        WavWriter wav;
        TakeJournal journal;
        std::vector<uint8_t> staging;
        int64_t frames = 0;
    };

    struct RecordedTakeInfo {
        int trackId = 0;
        int64_t frames = 0;
        std::string path;
    };

    struct RecordResultData {
        int64_t startFrame = -1;
        int64_t dropped = 0;
        bool ioOk = true;
        int64_t loopStart = -1;  // cycle recording region, -1 when linear
        int64_t loopEnd = -1;
        std::vector<RecordedTakeInfo> takes;
    };

    struct RecordSession {
        std::vector<std::unique_ptr<RecordTarget>> targets;
        // What the speaker plays while the take runs, frame for frame with it.
        // Null unless setPlayedDir asked for it.
        std::unique_ptr<WavWriter> played;
        std::string playedPath;
        // The input's frame layout when the take started. The record thread
        // demuxes with these, never with the engine's live copies: a device
        // change reopens the streams (possibly on an input with another
        // layout) while this session's tail is still being drained.
        int bytesPerFrame = 0;
        int bytesPerSample = 0;
        int inChannels = 1;
        std::atomic<bool> finalizing{false};  // claims the finalize, once
        std::atomic<bool> done{false};
        bool startNoted = false;  // record thread
        RecordResultData result;
    };

    // One retired graph object, waiting out the callback. Exactly one of the
    // five is set; the shared_ptr form keeps a removed TrackRT (and the chain
    // its destructor deletes) alive past the last disk-thread reference.
    struct Retired {
        TrackArray* array = nullptr;
        EffectChain* chain = nullptr;
        std::shared_ptr<TrackRT> track;
        SampleBank* bank = nullptr;
        HitList* hits = nullptr;
        uint64_t tick = 0;
    };

    // Per-track burst peak, published by the callback with relaxed stores.
    struct MeterSlot {
        std::atomic<int> id{0};
        std::atomic<float> peak{0.0f};
    };

    AudioEngine();
    ~AudioEngine();

    // Callback thread only, all five, and only from onAudioReady.
    // applyFaderPanMeter writes the master output and returns its burst peak.
    void captureInput(oboe::AudioStream* in, bool mayStart);
    void inputReadError(oboe::Result error);
    void noteStreamLoss();
    void tuneOutput(oboe::AudioStream* out, oboe::AudioStream* in, int frames);
    void adoptSeek(uint64_t gen);
    void keepTails(int frames);
    void adoptChain(TrackRT& tr);
    void letGoOfOldChain(TrackRT& tr);
    void runChain(TrackRT& tr, float* buf, int frames, const MixClock& at, bool rolling, bool voices);
    void levelOutput(float* out, int frames);
    void mixTracks(int frames, bool rolling, bool taking, bool inputLive);
    float applyFaderPanMeter(TrackRT& tr, const float* in, float* out, int frames, float gain,
                             float pan);
    void advancePlayhead(int frames);

    void diskLoop();
    void recordLoop();
    // False (and counted, and logged once per generation) when the caller's
    // song is no longer the open one. Call with mControlMutex held.
    bool acceptGenLocked(int64_t gen, const char* what);
    void resetSongScopeLocked();
    void playLocked();
    void stopAllLocked();
    std::string startRecordLocked(const std::string& dir, const std::string& baseName,
                                  int64_t countInFrames, int64_t frameLimit);
    bool finishRecordAsyncLocked(bool keepRolling);
    void buildClickBuffersLocked();
    void renderClickInto(float* stereoOut, int frames, int64_t gridStart);
    // Callback thread: the click, as late as the song it counts.
    std::vector<float> mClickBuf;
    HoldBack mClickHold, mDirectHold;
    MixClock mPosition{0};  // unwrapped frame since the last seek, callback only
    int mSlowest = 0;  // cumulative track and bus latency, this burst
    // Timeline position for a virtual (monotonic) render position, given the
    // generation's start position. Identity unless the loop wraps.
    int64_t loopTimelineOf(int64_t virtualPos, int64_t genOrigin) const;
    void demuxAppend(RecordSession& s, const uint8_t* data, size_t bytes);
    void finalizeRecordSession(RecordSession& s);
    void publishRecordResultLocked(RecordSession& s);
    void rebuildTrackArrayLocked();
    // Park graph memory the callback may still be reading. Call it *after* the
    // replacement is published: the tick is sampled here, and sampling it
    // before the swap would let a burst that already read the old pointer run
    // past the two-tick window.
    void retireLocked(TrackArray* array, EffectChain* chain, std::shared_ptr<TrackRT> track,
                      SampleBank* bank = nullptr, HitList* hits = nullptr);
    // Callback only: starts the timeline hits and the preview hits that fall
    // in this burst.
    void scheduleHits(int frames, bool rolling);
    void drainRetiredLocked(bool force);
    void wakeDiskLocked();
    void wakeRecordLocked();
    TrackRT* trackForParamsLocked(int trackId);
    int64_t requestedPositionLocked() const;
    void bumpGenLocked(int64_t position);
    void closeStreamsLocked();
    std::string openInputLocked(int inputDeviceId, bool builtinMic);
    void closeInputLocked();
    // Control thread, without the lock: fades the output out and waits, a few
    // hundredths of a second at most, for the last of it to be played.
    void hush();
    // With the streams down: the callback's own state as if it had never run.
    void restCallbackLocked();
    int32_t bufferFor(bool live) const;
    bool hearsLive(const TrackRT& tr) const {
        return tr.armed.load(std::memory_order_relaxed) && tr.monitor.load(std::memory_order_relaxed) &&
               tr.inputMode.load(std::memory_order_relaxed) != kInputNone;
    }

    // Streams.
    std::shared_ptr<oboe::AudioStream> mInStream;
    std::shared_ptr<oboe::AudioStream> mOutStream;
    int mRequestedOutputId = 0, mRequestedInputId = 0;  // control lock
    std::atomic<bool> mInputReader{false};
    std::atomic<oboe::AudioStream*> mInRaw{nullptr};  // callback's view of the input
    // Written on the control thread at open/close. Atomic so the 30 Hz state
    // poll can read them without taking mControlMutex.
    std::atomic<bool> mStreamsOpen{false};
    std::atomic<bool> mInputOpen{false};
    std::atomic<int> mSampleRate{48000};
    std::atomic<int> mInChannels{0};  // 1 (phone mic) or 2 (interface)
    std::atomic<int> mInDeviceId{0};
    int mInBytesPerFrame = 0;
    int mInBytesPerSample = 0;
    oboe::AudioFormat mInFormat = oboe::AudioFormat::Invalid;
    // Fixed capacity, written in place by openStreams with the streams down:
    // the callback reads both every burst and nothing may ever move them.
    std::array<uint8_t, static_cast<size_t>(kInBufFrames) * kMaxInFrameBytes> mInBuf{};
    std::array<float, static_cast<size_t>(kInBufFrames) * 2> mInFloat{};  // stereo float, callback
    int32_t mInFramesThisBurst = 0;               // callback thread only
    // Hearing yourself: the input paced to the output (see MonitorFifo.h), and
    // this burst's share of it. Callback-owned; reset with the streams down.
    MonitorFifo mMonitor;
    std::array<float, static_cast<size_t>(kMaxBurst) * 2> mMonFloat{};
    std::atomic<int64_t> mMonUnderrunsPub{0}, mMonSkipsPub{0};
    std::atomic<int> mMonCushionPub{0}, mMonFillPub{0};
    // Speaker buffer. Opened at two bursts; the callback adds one burst each
    // time the device reports a dropout, up to the stream's capacity.
    int32_t mOutBurst = 0;            // set at open, streams down
    int32_t mOutBufferFrames = 0;     // callback-owned once open
    int32_t mOutBufferCap = 0;        // set at open
    int32_t mInputXRunsSeen = -1, mOutputXRunsSeen = -1;  // callback only
    bool mWroteInputLoss = false;  // callback only, reset with streams down
    int mTuneCountdown = 0;           // callback only
    int mExtraBursts = 0;             // learned from dropouts, kept while the device stays
    int mBufferDevice = -1;           // the device they were learned on
    bool mHearsLive = false;          // callback only: a track passes the input through
    int64_t mByHandLeft = 0;          // callback only: frames since a pad or key, counting down
    int32_t mOutBufferAsked = 0;      // callback only
    std::atomic<int64_t> mInXRunsPub{0}, mOutXRunsPub{0};
    std::atomic<bool> mInXRunsAvailable{false}, mOutXRunsAvailable{false};
    AudioDiagnostics mAudioDiagnostics;
    InputCalibrationCapture mInputCalibration;
    std::atomic<uint64_t> mCalibrationVersion{0}, mCalibrationLostVersion{0};
    bool mInputXrunsTrustworthy = false;  // set with streams closed
    bool mCalibrationQuietXrunsChecked = false, mCalibrationGapsChecked = false;  // control lock
    int mCalibrationXruns = -1;  // control lock
    std::string mCalibrationFailure;  // control lock
    void cancelInputCalibrationLocked();
    AudioRouteReport mReportInput, mReportOutput;  // control lock
    int mReportRequestedRate = 0;
    bool mReportBuiltinMic = false;
    std::atomic<int64_t> mRingsDry{0};  // times the disk was late for a track
    std::atomic<int> mOutBufferPub{0};
    std::atomic<int> mOutExtraPub{0};
    // The output as a whole: under full scale, and up from or down to nothing.
    PeakGuard mGuard;
    std::atomic<bool> mHush{false};
    std::atomic<bool> mHushed{false};
    float mOutGate = 0.0f;            // callback only
    int mSettleLeft = 0;              // callback only: frames until the input is believed
    float mInGainNow = -1.0f;         // callback only: gliding to mInputGain; below 0 not set
    bool mWasRolling = false;         // callback only
    int mFadeInAt = kFadeIn;          // callback only: how far what started has come in
    int64_t mClickAt = 0;             // callback only: where the click would go on
    bool mClickWas = false;
    int mInDrainReadsLeft = kMaxDrainReads;       // callback thread only
    std::atomic<float> mInPeak[2] = {{0.0f}, {0.0f}};
    std::atomic<float> mInputGain{1.0f};

    // Song scope. mSongGen is the only generation whose mutations are
    // accepted; 0 means no song is open (nothing song-scoped is accepted).
    std::atomic<int64_t> mSongGen{0};
    std::atomic<int64_t> mDroppedCalls{0};
    bool mDropLogged = false;  // one log per generation; under mControlMutex

    // Track graph.
    std::mutex mControlMutex;
    std::map<int, std::shared_ptr<TrackRT>> mRegistry;
    // Bumped under mControlMutex on every registry change, so the disk thread
    // can hold its snapshot across wakes.
    std::atomic<uint64_t> mRegistryVersion{1};
    std::vector<Retired> mRetired;  // under mControlMutex
    std::atomic<TrackArray*> mTracksRT{nullptr};
    TrackRT mMaster{-1, false};
    MeterSlot mMeterSlots[kMaxMeters];
    std::atomic<int> mMeterCount{0};
    std::atomic<float> mMasterPeak{0.0f};

    // Transport / seek protocol.
    std::atomic<int> mTransport{kTransportStopped};
    std::atomic<int64_t> mPlayhead{0};
    std::atomic<int64_t> mPendingSeek{0};
    std::atomic<uint64_t> mSeekGen{1};
    std::atomic<uint64_t> mPrimedGen{0};
    uint64_t mCbGen = 0;                   // callback thread only
    bool mFpuConfigured = false;           // callback thread only (FTZ setup)
    std::atomic<uint64_t> mCbGenSeen{0};   // callback publishes its adopted gen
    std::atomic<uint64_t> mTicks{0};

    // Mix scratch (callback only).
    std::vector<float> mMixBuf;
    std::vector<float> mSung;  // the song's voices as they were recorded, mono
    std::vector<float> mSwapBuf;  // the old chain's half of a swap

    // Sampler. The bank is published like the track array; the voices and
    // the trigger queue's read side belong to the callback.
    struct SampleTrigger {
        int32_t index;
        float velocity;
    };
    std::atomic<SampleBank*> mSamplesRT{nullptr};
    std::atomic<HitList*> mHitsRT{nullptr};
    std::atomic<HitList*> mPreviewRT{nullptr};
    const HitList* mCbPreview = nullptr;  // callback only: the list mPreviewPos belongs to
    int64_t mPreviewPos = 0;              // callback only; below 0 before the first pass
    int64_t mPreviewFrom = 0;             // callback only: where this burst found it
    void renderPreviewClick(float* stereoOut, int frames);
    std::atomic<int64_t> mPreviewPosPub{-1};
    RingBuffer mTriggers{sizeof(SampleTrigger) * 256};
    VoicePool mVoices;
    RingBuffer mDeckEvents{sizeof(ScratchDeck::Event) * 256};
    ScratchDeck mDeck;  // callback only, but for what it publishes
    std::atomic<LiveSource*> mLive{nullptr};
    std::atomic<int> mLiveTrack{0};

    LatencyProbe mProbe;

    // Metronome / count-in / loop.
    std::atomic<bool> mClickEnabled{false};
    std::atomic<int64_t> mFramesPerBeat{24000};  // 120 bpm at 48 kHz
    std::atomic<int> mBeatsPerBar{4};
    std::atomic<int64_t> mCountdown{0};  // count-in frames left; 0 = none
    // Fixed capacity for the same reason as the input buffers. mClickFrames is
    // how much of them is live.
    std::array<float, kMaxClickFrames> mClickAccent{}, mClickNormal{};
    std::atomic<int> mClickFrames{0};
    std::atomic<bool> mLoopEnabled{false};
    std::atomic<int64_t> mLoopStart{0};
    std::atomic<int64_t> mLoopEnd{0};
    int64_t mDiskGenOrigin = 0;  // disk-thread-owned
    // Published by the disk thread each pass from its renderer; read by the
    // state poll. See kStMissingTakes.
    std::atomic<int> mMissingTakes{0};

    // Recording.
    std::unique_ptr<RingBuffer> mRecRing;
    // The other half of a take sung without headphones: the output callback's
    // stereo floats, on their way to RecordSession::played.
    std::unique_ptr<RingBuffer> mPlayedRing;
    std::atomic<bool> mKeepPlayed{false};    // for the take that is running
    std::atomic<bool> mPlayedBroken{false};  // a gap: the file would be out of step
    std::string mTakeNote;                   // under mControlMutex
    std::string mPlayedDir;                  // under mControlMutex
    std::atomic<bool> mRecCapture{false};
    std::atomic<int> mRecEndReason{kRecEndAsked};
    std::atomic<uint64_t> mRecStopTick{0};
    std::atomic<int64_t> mRecStartFrame{-1};
    std::atomic<int64_t> mRecFramesCaptured{0};
    std::atomic<int64_t> mRecFrameLimit{0};  // zero for open-ended takes
    std::atomic<int64_t> mRecDropped{0};
    std::atomic<int64_t> mRecSilent{0};
    std::atomic<RecordSession*> mRecSession{nullptr};
    std::unique_ptr<RecordSession> mRecSessionOwned;  // under mControlMutex
    std::atomic<bool> mRecPending{false};             // a session is live or finalizing
    int64_t mRecSessionGen = 0;  // song generation that started it; under mControlMutex
    std::atomic<bool> mRecResultReady{false};         // a result awaits collection
    RecordResultData mRecResult;                      // under mControlMutex
    std::string mRecError;                            // under mControlMutex

    std::atomic<bool> mDeviceLost{false};

    // Threads. mDiskWake/mRecWake are the "look again" flags the CV
    // predicates read; both live under mControlMutex.
    std::thread mDiskThread;
    std::thread mRecordThread;
    std::condition_variable mDiskCv;
    std::condition_variable mRecCv;
    bool mDiskWake = false;
    bool mRecWake = false;
    std::atomic<bool> mQuit{false};
};
