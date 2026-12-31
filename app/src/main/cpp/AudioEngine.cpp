#ifdef __EMSCRIPTEN__
#include "DesktopFx.h"
#endif
#include "AudioEngine.h"

#include <android/log.h>
#include <sys/resource.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cinttypes>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <locale>
#include <iomanip>
#ifdef __ANDROID__
#include <oboe/OboeExtensions.h>
#endif
#include <sstream>

#include "EffectHost.h"
#include "Mix.h"
#include "OboeWav.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "PawEngine", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PawEngine", __VA_ARGS__)

namespace {

void sleepMs(int ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); }

// Ring refill and take writing must outrank UI work: at default priority they
// compete with Compose recomposition, which turns a busy screen into underrun
// risk. -16 is Android's THREAD_PRIORITY_AUDIO.
void raiseServicePriority() {
    (void)setpriority(PRIO_PROCESS, static_cast<id_t>(gettid()), -16);
}

// Denormals in the reverb/filter tails cost tens of times a normal multiply on
// some cores. Flushing them to zero is a per-thread FPU mode, so the audio
// thread has to set it itself, once, on its first burst.
void enableFlushToZero() {
#if defined(__aarch64__)
    uint64_t fpcr = 0;
    asm volatile("mrs %0, fpcr" : "=r"(fpcr));
    fpcr |= 1ull << 24;  // FZ: flush denormal inputs and results to zero
    asm volatile("msr fpcr, %0" : : "r"(fpcr));
#endif
}

}  // namespace

AudioEngine::TrackRT::TrackRT(int trackId, bool withRing) : id(trackId) {
    if (withRing) {
        ring = std::make_unique<RingBuffer>(kRingBytes);
        scratch.assign(static_cast<size_t>(kMaxBurst) * 2, 0.0f);
        hold.prepare();
    }
}

AudioEngine::TrackRT::~TrackRT() {
    delete chain.load(std::memory_order_relaxed);
}

AudioEngine& AudioEngine::instance() {
    static AudioEngine engine;
    return engine;
}

AudioEngine::AudioEngine() {
    mMixBuf.assign(static_cast<size_t>(kMaxBurst) * 2, 0.0f);
    mSung.assign(static_cast<size_t>(kMaxBurst), 0.0f);
    mSwapBuf.assign(static_cast<size_t>(kMaxBurst) * 2, 0.0f);
    mClickBuf.assign(static_cast<size_t>(kMaxBurst) * 2, 0.0f);
    mClickHold.prepare(3);  // source, return and master latency
    mDirectHold.prepare();
    mRecRing = std::make_unique<RingBuffer>(1u << 21);
    mPlayedRing = std::make_unique<RingBuffer>(1u << 21);
    mTracksRT.store(new TrackArray());
    mDiskThread = std::thread([this] { diskLoop(); });
    mRecordThread = std::thread([this] { recordLoop(); });
}

AudioEngine::~AudioEngine() { shutdown(); }

void AudioEngine::shutdown() {
    PAW_ASSERT_CONTROL();
    if (mQuit.exchange(true)) return;
    hush();
    {
        std::lock_guard<std::mutex> lock(mControlMutex);
        mRecCapture.store(false);
        closeStreamsLocked();
        wakeDiskLocked();  // both loops may be parked on their CV
        wakeRecordLocked();
    }
    if (mDiskThread.joinable()) mDiskThread.join();
    if (mRecordThread.joinable()) mRecordThread.join();
    // Threads are gone and the callback with them; free the graph directly.
    delete mTracksRT.exchange(nullptr);
    delete mSamplesRT.exchange(nullptr);
    delete mHitsRT.exchange(nullptr);
    delete mPreviewRT.exchange(nullptr);
    {
        std::lock_guard<std::mutex> lock(mControlMutex);
        drainRetiredLocked(true);
    }
    if (mRecSessionOwned) finalizeRecordSession(*mRecSessionOwned);
}

// ---------------------------------------------------------------- streams --

std::string AudioEngine::openStreams(int inputDeviceId, int outputDeviceId, int sampleRate,
                                     bool builtinMic) {
    PAW_ASSERT_CONTROL();
    hush();
    std::lock_guard<std::mutex> lock(mControlMutex);
    mTransport.store(kTransportStopped, std::memory_order_relaxed);
    // Only a route change reopens streams under a live take: say so, so the
    // controller can carry on recording on the new route instead of treating
    // it as a stop the singer asked for.
    if (mRecCapture.exchange(false, std::memory_order_acq_rel)) {
        mRecEndReason.store(kRecEndRoute, std::memory_order_relaxed);
        mAudioDiagnostics.interrupted();
    }
    // A count-in cut short by the reopen must not resume as a frozen number.
    mCountdown.store(0, std::memory_order_release);
    closeStreamsLocked();

    mInXRunsAvailable.store(false, std::memory_order_relaxed);
    mOutXRunsAvailable.store(false, std::memory_order_relaxed);
    mInputXRunsSeen = mOutputXRunsSeen = -1;
    mInputXrunsTrustworthy = false;
    mInXRunsPub.store(0, std::memory_order_relaxed);
    mOutXRunsPub.store(0, std::memory_order_relaxed);
    mReportRequestedRate = sampleRate;
    mReportBuiltinMic = builtinMic;
    mReportInput = {};
    mReportOutput = {};
    const auto failed = [&](std::string message, oboe::Result error) {
        mAudioDiagnostics.error(error);
        closeStreamsLocked();
        return message;
    };

    oboe::AudioStreamBuilder outB;
    outB.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Exclusive)
            ->setUsage(oboe::Usage::Media)
            ->setFormat(oboe::AudioFormat::Float)
            ->setFormatConversionAllowed(true)
            ->setSampleRate(sampleRate)
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
            ->setChannelCount(2)
            ->setDeviceId(outputDeviceId)
            ->setDataCallback(this)
            ->setErrorCallback(this);
    oboe::Result r = outB.openStream(mOutStream);
    if (r != oboe::Result::OK) {
        outB.setSharingMode(oboe::SharingMode::Shared);
        r = outB.openStream(mOutStream);
    }
    if (r != oboe::Result::OK)
        return failed(std::string("output stream open failed: ") + oboe::convertToText(r), r);
    mReportOutput = AudioRouteReport::of(*mOutStream, outputDeviceId, 2);
    // The transport, project and WAV headers all use the project's sample clock.
    // Oboe may convert hardware to that clock but the app-facing stream must match it.
    if (mReportOutput.rate != sampleRate)
        return failed("Output can't use this project's sample rate (" + std::to_string(sampleRate) +
                      " Hz; opened at " + std::to_string(mReportOutput.rate) + " Hz)", oboe::Result::ErrorInvalidRate);
    if (mOutStream->getFormat() != oboe::AudioFormat::Float || mReportOutput.channels != 2)
        return failed("Output didn't open as stereo float audio", oboe::Result::ErrorInvalidFormat);

    if (const auto error = openInputLocked(inputDeviceId, builtinMic); !error.empty()) {
        closeStreamsLocked();
        return error;
    }
    mRequestedOutputId = outputDeviceId;

    mSampleRate.store(sampleRate, std::memory_order_relaxed);
    mAudioDiagnostics.routeOpening();
    mWroteInputLoss = false;
    // Hearing yourself starts over on every route: a new cushion for the new
    // input's bursts, nothing of the old one's.
    mMonitor.reset();
    mMonFloat.fill(0.0f);
    mMonUnderrunsPub.store(0, std::memory_order_relaxed);
    mMonSkipsPub.store(0, std::memory_order_relaxed);
    mMonCushionPub.store(0, std::memory_order_relaxed);
    mMonFillPub.store(0, std::memory_order_relaxed);
    // How much sound the speaker has in hand. Two bursts, the usual floor, is
    // 4 ms on many phones: a processor that is late once is heard as a click.
    // So it is only that short, or nearly, while somebody hears themselves
    // through the app. It grows by a burst on every reported dropout, and what
    // a device needed is remembered for the next time it is opened: a singer
    // who plugs in again shouldn't pay for it with the same clicks.
    mOutBurst = mOutStream->getFramesPerBurst();
    mOutBufferCap = mOutStream->getBufferCapacityInFrames();
    if (outputDeviceId != mBufferDevice) {
        mBufferDevice = outputDeviceId;
        mExtraBursts = 0;
    }
    mHearsLive = false;
    for (const auto& [id, tr] : mRegistry) mHearsLive = mHearsLive || hearsLive(*tr);
    if (const int32_t want = bufferFor(mHearsLive); want > 0) {
        auto set = mOutStream->setBufferSizeInFrames(want);
        (void)set;
    }
    // Lets the processor know in time how much there is to do.
    mOutStream->setPerformanceHintEnabled(true);
    mOutBufferFrames = mOutStream->getBufferSizeInFrames();
    if (auto x = mOutStream->getXRunCount()) {
        mOutputXRunsSeen = x.value();
        mOutXRunsAvailable.store(true, std::memory_order_relaxed);
    }
    mTuneCountdown = 0;
    mRingsDry.store(0, std::memory_order_relaxed);
    mOutBufferAsked = 0;
    mOutBufferPub.store(mOutBufferFrames, std::memory_order_relaxed);
    mOutExtraPub.store(std::max(0, mOutBufferFrames - 2 * mOutBurst), std::memory_order_relaxed);
    restCallbackLocked();

    mInDrainReadsLeft = kMaxDrainReads;
    // A reopen gets a fresh callback thread with a default FPU mode, and both
    // flags are callback-owned with the callback stopped right now. The debug
    // role check forgets the old callback thread for the same reason.
    mFpuConfigured = false;
    PAW_RT_FORGET_THREAD();
    mDeviceLost.store(false, std::memory_order_relaxed);
    buildClickBuffersLocked();  // streams are closed: no callback reads these

    r = mOutStream->requestStart();
    if (r != oboe::Result::OK) {
        return failed(std::string("output start failed: ") + oboe::convertToText(r), r);
    }

    mAudioDiagnostics.routeOpened();
    mInputOpen.store(mInStream != nullptr, std::memory_order_release);
    mStreamsOpen.store(true, std::memory_order_release);
    wakeDiskLocked();  // there is a consumer again
    LOGI("streams open: rate=%d in=%s", mOutStream->getSampleRate(),
         mInStream ? "yes" : "no");
    return "";
}

// Android starts output on its own. Input-only changes leave the transport,
// effect chains and output callback running.
std::string AudioEngine::openDemandStreams(int inputDeviceId, int outputDeviceId, int sampleRate,
                                           bool builtinMic) {
    PAW_ASSERT_CONTROL();
    {
        std::lock_guard<std::mutex> lock(mControlMutex);
        if (mStreamsOpen.load(std::memory_order_acquire) &&
            !mDeviceLost.load(std::memory_order_acquire) &&
            mRequestedOutputId == outputDeviceId && mSampleRate.load() == sampleRate) {
            if (mRequestedInputId == inputDeviceId && (!inputDeviceId || mReportBuiltinMic == builtinMic)) return "";
            // The controller keeps demand through punch-out and the writer drain.
            if (mRecSessionOwned) return "Wait for the current take to finish";
            closeInputLocked();
            return openInputLocked(inputDeviceId, builtinMic);
        }
    }
    auto error = openStreams(0, outputDeviceId, sampleRate, builtinMic);
    if (!error.empty() || !inputDeviceId) return error;
    std::lock_guard<std::mutex> lock(mControlMutex);
    return openInputLocked(inputDeviceId, builtinMic);
}

void AudioEngine::releaseIdleInput() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (mInStream && !mRecSessionOwned) closeInputLocked();
}

std::string AudioEngine::openInputLocked(int inputDeviceId, bool builtinMic) {
    if (!inputDeviceId) return "";
    const int sampleRate = mOutStream->getSampleRate();
    mReportBuiltinMic = builtinMic;
    const auto failed = [&](std::string message, oboe::Result error) {
        mAudioDiagnostics.error(error);
        closeInputLocked();
        return message;
    };
    oboe::AudioStreamBuilder inB;
    inB.setDirection(oboe::Direction::Input)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Exclusive)
            ->setInputPreset(builtinMic ? oboe::InputPreset::Camcorder
                                        : oboe::InputPreset::Unprocessed)
            ->setSampleRate(mOutStream->getSampleRate())
            ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
            ->setChannelCount(2)
            ->setDeviceId(inputDeviceId);
    int requestedChannels = 2;
    auto r = inB.openStream(mInStream);
    if (r != oboe::Result::OK) {
        inB.setSharingMode(oboe::SharingMode::Shared);
        r = inB.openStream(mInStream);
    }
    if (r != oboe::Result::OK && !builtinMic) {
        // A single-channel USB endpoint may reject both stereo opens.
        requestedChannels = 1;
        inB.setChannelCount(requestedChannels);
        r = inB.openStream(mInStream);
    }
    if (r != oboe::Result::OK)
        return failed(std::string("input stream open failed: ") + oboe::convertToText(r), r);
    mReportInput = AudioRouteReport::of(*mInStream, inputDeviceId, requestedChannels);
    if (mReportInput.rate != sampleRate)
        return failed("Microphone can't use this project's sample rate (" + std::to_string(sampleRate) +
                      " Hz; opened at " + std::to_string(mReportInput.rate) + " Hz)", oboe::Result::ErrorInvalidRate);
    const int inCh = mReportInput.channels;
    if (inCh < 1 || inCh > 2)
        return failed("Input stream has " + std::to_string(inCh) + " channels, expected 1 or 2", oboe::Result::ErrorInvalidFormat);
    mInFormat = mInStream->getFormat();
    mInBytesPerFrame = mInStream->getBytesPerFrame();
    mInBytesPerSample = mInStream->getBytesPerSample();
    const int pcmBytes = AudioRouteReport::sampleBytes(mInFormat);
    if (pcmBytes == 0 || mInBytesPerSample != pcmBytes || mInBytesPerFrame != inCh * pcmBytes ||
        mInBytesPerFrame > kMaxInFrameBytes)
        return failed("Input stream didn't open with a supported PCM format", oboe::Result::ErrorInvalidFormat);
    mInChannels.store(inCh, std::memory_order_relaxed);
    mInDeviceId.store(mInStream->getDeviceId(), std::memory_order_relaxed);

#ifdef __ANDROID__
    // The non-MMAP AAudio input implementation can return a stub zero.
    mInputXrunsTrustworthy = oboe::OboeExtensions::isMMapUsed(mInStream.get());
#elif !defined(__EMSCRIPTEN__)
    mInputXrunsTrustworthy = mInStream->reportsInputXruns();
#endif
    if (auto x = mInputXrunsTrustworthy ? mInStream->getXRunCount()
                                       : oboe::ResultWithValue<int32_t>(oboe::Result::ErrorUnavailable)) {
        mInputXRunsSeen = x.value();
        mInXRunsAvailable.store(true, std::memory_order_relaxed);
    }
    mInDrainReadsLeft = kMaxDrainReads;
    mSettleLeft = kSettle;
    mInGainNow = -1.0f;
    mMonitor.reset();
    mMonUnderrunsPub.store(0, std::memory_order_relaxed);
    mMonSkipsPub.store(0, std::memory_order_relaxed);
    mMonCushionPub.store(0, std::memory_order_relaxed);
    mMonFillPub.store(0, std::memory_order_relaxed);
    mWroteInputLoss = false;
    r = mInStream->requestStart();
    if (r != oboe::Result::OK)
        return failed(std::string("input start failed: ") + oboe::convertToText(r), r);
    mRequestedInputId = inputDeviceId;
    mInRaw.store(mInStream.get());
    mInputOpen.store(true, std::memory_order_release);
    return "";
}

void AudioEngine::closeInputLocked() {
    mInRaw.store(nullptr);
    // The RT reader announces itself before loading the pointer. Once detached,
    // a new burst cannot read the stream or the input-owned buffers.
    while (mInputReader.load()) sleepMs(1);
    if (mInStream) {
        mProbe.cancel();
        cancelInputCalibrationLocked();
        mInStream->stop();
        mInStream->close();
        mInStream.reset();
    }
    mRequestedInputId = 0;
    mInputOpen.store(false, std::memory_order_release);
    mInXRunsAvailable.store(false, std::memory_order_relaxed);
    mInXRunsPub.store(0, std::memory_order_relaxed);
    mInputXRunsSeen = -1;
    mInputXrunsTrustworthy = false;
    mReportInput = {};
}

void AudioEngine::closeStreamsLocked() {
    cancelInputCalibrationLocked();
    mInRaw.store(nullptr, std::memory_order_release);
    if (mOutStream) mOutStream->stop();  // synchronous: no callback in flight after this
    closeInputLocked();
    if (mOutStream) {
        mOutStream->close();
        mOutStream.reset();
    }
    mInputOpen.store(false, std::memory_order_release);
    mStreamsOpen.store(false, std::memory_order_release);
    PAW_RT_FORGET_THREAD();  // that callback thread is gone
    restCallbackLocked();    // and holds on to nothing any more
}

void AudioEngine::hush() {
    if (!mStreamsOpen.load(std::memory_order_acquire)) return;
    mHushed.store(false, std::memory_order_relaxed);
    mHush.store(true, std::memory_order_release);
    uint64_t tick = mTicks.load(std::memory_order_acquire);
    for (int waited = 0, still = 0; waited < 80 && still < 25 && !mHushed.load(std::memory_order_acquire); ++waited) {
        sleepMs(1);
        const uint64_t now = mTicks.load(std::memory_order_acquire);
        still = now == tick ? still + 1 : 0;  // no callback, nothing to wait for
        tick = now;
    }
    // The fade is in the speaker's buffer now, and closing would throw it away.
    const int rate = std::max(8000, mSampleRate.load(std::memory_order_relaxed));
    if (mHushed.load(std::memory_order_acquire)) sleepMs(std::clamp(1000 * mOutBufferPub.load(std::memory_order_relaxed) / rate + 2, 2, 40));
}

void AudioEngine::restCallbackLocked() {
    auto rest = [](TrackRT& tr) {
        for (EffectChain* c : {tr.nowChain, tr.oldChain}) if (c) c->held.store(false, std::memory_order_relaxed);
        tr.nowChain = tr.oldChain = nullptr;
        tr.swapping = false;
        tr.newHere = true;
        tr.tailFrames = 0;
        tr.owed = 0;
        tr.hearGate = 0.0f;
    };
    for (auto& [id, tr] : mRegistry) rest(*tr);
    rest(mMaster);
    mGuard.rest();
    mHush.store(false, std::memory_order_relaxed);
    mHushed.store(false, std::memory_order_relaxed);
    mOutGate = 0.0f;
    mSettleLeft = kSettle;
    mInGainNow = -1.0f;
    mWasRolling = mClickWas = false;
    mFadeInAt = kFadeIn;
    mByHandLeft = 0;
    mDeckEvents.discardAll();
    mDeck.rest();
}

// What the speaker buffer should hold, in whole bursts.
int32_t AudioEngine::bufferFor(bool live) const {
    if (mOutBurst <= 0) return 0;
    const int32_t least = live ? kBufferLive : kBufferCalm;
    int32_t bursts = std::max(live ? 2 : 4, (least + mOutBurst - 1) / mOutBurst) + mExtraBursts;
    if (mOutBufferCap > 0) bursts = std::min(bursts, std::max(1, mOutBufferCap / mOutBurst));
    return bursts * mOutBurst;
}

int AudioEngine::routeLatencyFrames() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!mOutStream) return -1;
    const int rate = mOutStream->getSampleRate();
    if (rate <= 0) return -1;
    // calculateLatencyMillis needs a stream timestamp, which AAudio only has
    // once the route has produced frames; a just-started stream reports
    // nothing, hence -1 rather than 0.
    auto out = mOutStream->calculateLatencyMillis();
    if (!out) return -1;
    double ms = out.value();
    if (mInStream) {
        auto in = mInStream->calculateLatencyMillis();
        if (in) ms += in.value();
    }
    if (ms <= 0.0) return -1;
    return static_cast<int>(ms * rate / 1000.0 + 0.5);
}

int AudioEngine::outputLatencyFrames() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!mOutStream) return -1;
    const auto ms = mOutStream->calculateLatencyMillis();
    if (!ms || ms.value() <= 0.0) return -1;
    return static_cast<int>(ms.value() * mOutStream->getSampleRate() / 1000.0 + 0.5);
}

int AudioEngine::songLateFrames() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    // The chains are only ever swapped and freed under this lock.
    auto late = [](const TrackRT& tr) {
        const EffectChain* chain = tr.chain.load(std::memory_order_relaxed);
#ifdef __EMSCRIPTEN__
        DesktopFx::Read read;
        return DesktopFx::delay(tr.id, chain ? chain->lateness() : 0);
#else
        return chain ? chain->lateness() : 0;
#endif
    };
    MixGraph::Latency latency;
    for (const auto& [id, tr] : mRegistry) latency.add(tr->routing->bus, late(*tr));
    return latency.total() + late(mMaster);
}

void AudioEngine::closeStreams() {
    PAW_ASSERT_CONTROL();
    hush();
    std::lock_guard<std::mutex> lock(mControlMutex);
    mTransport.store(kTransportStopped, std::memory_order_relaxed);
    mRecCapture.store(false, std::memory_order_release);
    closeStreamsLocked();
    // The callback is stopped, so nothing can still be reading the retired
    // graph: free it here rather than leave it to the disk thread's next wake.
    drainRetiredLocked(true);
}

void AudioEngine::setAudioDiagnostics(bool enabled) {
    PAW_ASSERT_CONTROL();
    mAudioDiagnostics.set(enabled);
}

std::string AudioEngine::audioDiagnostics() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    std::ostringstream out;
    out.imbue(std::locale::classic());
    out << "{\"version\":1,\"projectRateHz\":" << mReportRequestedRate << ",\"input\":";
    mReportInput.print(out);
    out << ",\"output\":";
    mReportOutput.print(out);
    out << ",\"requestedInputPreset\":\"" << (!mReportInput.rate ? "none" : mReportBuiltinMic ? "Camcorder" : "Unprocessed")
        << "\",\"inputXrunsOnStream\":";
    if (mInXRunsAvailable.load(std::memory_order_relaxed)) out << mInXRunsPub.load(std::memory_order_relaxed);
    else out << "null";
#ifdef __ANDROID__
    out << ",\"inputMmap\":";
    if (mInStream) {
        out << (mInputXrunsTrustworthy ? "true" : "false")
            << ",\"inputSharingMode\":" << static_cast<int>(mInStream->getSharingMode())
            << ",\"inputPerformanceMode\":" << static_cast<int>(mInStream->getPerformanceMode());
    } else out << "null";
#endif
    out << ",\"outputXrunsOnStream\":";
    if (mOutXRunsAvailable.load(std::memory_order_relaxed)) out << mOutXRunsPub.load(std::memory_order_relaxed);
    else out << "null";
    out << ",\"outputBufferFrames\":" << mOutBufferPub.load(std::memory_order_relaxed)
        << ",\"playbackRingStarvationsOnStream\":" << mRingsDry.load(std::memory_order_relaxed)
        << ",\"recordRingBytes\":" << mRecRing->capacity()
        << ",\"monitorUnderrunsOnStream\":" << mMonUnderrunsPub.load(std::memory_order_relaxed)
        << ",\"monitorSkippedFramesOnStream\":" << mMonSkipsPub.load(std::memory_order_relaxed)
        << ",\"monitorCushionFrames\":" << mMonCushionPub.load(std::memory_order_relaxed)
        << ",\"monitorFillFrames\":" << mMonFillPub.load(std::memory_order_relaxed)
        << ",\"monitorGain\":" << mInputGain.load(std::memory_order_relaxed)
        << ",\"inputOpen\":" << (mInputOpen.load(std::memory_order_relaxed) ? "true" : "false")
        << ",\"deviceLost\":" << (mDeviceLost.load(std::memory_order_relaxed) ? "true" : "false")
        << ',';
    mAudioDiagnostics.print(out);
    out << '}';
    return out.str();
}

// Calibration taps the existing pre-gain input read. It never owns an audio
// route, and taking the windows moves the buffers out before worker analysis.
void AudioEngine::cancelInputCalibrationLocked() {
    mCalibrationVersion.fetch_add(1, std::memory_order_acq_rel);
    mInputCalibration.clear();
    mCalibrationFailure.clear();
}

void AudioEngine::cancelInputCalibration() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    cancelInputCalibrationLocked();
}

std::string AudioEngine::beginInputCalibration(bool quiet) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!mInputOpen.load(std::memory_order_acquire) || !mInStream || mDeviceLost.load(std::memory_order_acquire))
        return "Microphone unavailable. Check permission and reconnect the selected input.";
    if (mRecSessionOwned || mTransport.load(std::memory_order_relaxed) != kTransportStopped)
        return "Stop playback and recording before calibrating.";
    if (std::any_of(mRegistry.begin(), mRegistry.end(), [&](const auto& track) { return hearsLive(*track.second); }))
        return "Turn off Hear yourself before calibrating to keep playback out of the measurement.";
    if (mPreviewRT.load(std::memory_order_acquire)) return "Stop the preview before calibrating.";
    if (!quiet && (mInputCalibration.state() != InputCalibrationCapture::Ready ||
                   mInputCalibration.failure() != InputCalibrationCapture::Failure::None))
        return "Repeat the quiet step after the input changes.";
    if (quiet) {
        cancelInputCalibrationLocked();
        mCalibrationQuietXrunsChecked = false;
        if (mReportInput.rate < 8000 || mReportInput.rate > 384000)
            return "This input rate is unavailable for calibration.";
    }
    mCalibrationXruns = -1;
    mCalibrationGapsChecked = false;
    if (mInputXrunsTrustworthy) {
        const auto xruns = mInStream->getXRunCount();
        if (xruns) mCalibrationXruns = xruns.value();
    }
    if (quiet) mInputCalibration.begin(mReportInput);
    else mInputCalibration.next();
    return {};
}

std::string AudioEngine::inputCalibrationStatus() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    using Capture = InputCalibrationCapture;
    if (!mCalibrationFailure.empty()) return mCalibrationFailure;
    const auto phase = mInputCalibration.state();
    const auto failure = mInputCalibration.failure();
    if (failure == Capture::Failure::Monitoring) {
        mCalibrationFailure = "Playback or Hear yourself interrupted calibration. Turn it off and retry.";
    } else if (failure == Capture::Failure::AnalysisGap) {
        mCalibrationFailure = "Analysis missed input frames. Start a fresh calibration.";
    } else if (failure == Capture::Failure::CaptureInterrupted ||
               (phase != Capture::Idle && mDeviceLost.load(std::memory_order_acquire))) {
        mCalibrationFailure = "Microphone capture was interrupted. Reconnect the input and retry.";
    } else if (phase == Capture::QuietDone || phase == Capture::Complete) {
        const auto xruns = mInputXrunsTrustworthy ? mInStream->getXRunCount()
                                                  : oboe::ResultWithValue<int32_t>(oboe::Result::ErrorUnavailable);
        if (xruns && mCalibrationXruns >= 0 && xruns.value() != mCalibrationXruns)
            mCalibrationFailure = "The microphone reported a capture discontinuity. Repeat calibration.";
        else if (phase == Capture::QuietDone) {
            mCalibrationQuietXrunsChecked = xruns && mCalibrationXruns >= 0;
            mInputCalibration.quietAccepted();
            return "quiet ready";
        } else {
            mCalibrationGapsChecked = mCalibrationQuietXrunsChecked && xruns && mCalibrationXruns >= 0;
            return "complete";
        }
    }
    if (!mCalibrationFailure.empty()) {
        mInputCalibration.clear();
        return mCalibrationFailure;
    }
    if (phase == Capture::Ready) return "quiet ready";
    return phase == Capture::Idle ? "idle" : "capturing";
}

std::string AudioEngine::finishInputCalibration(uint64_t version) {
    PAW_ASSERT_CONTROL();
    InputCalibrationCapture::Windows windows;
    unsigned selectedChannels = 0;
    bool gapsChecked = false;
    {
        std::lock_guard<std::mutex> lock(mControlMutex);
        if (inputCalibrationVersion() != version || mInputCalibration.state() != InputCalibrationCapture::Complete ||
            mInputCalibration.failure() != InputCalibrationCapture::Failure::None)
            return {};
        gapsChecked = mCalibrationGapsChecked;
        windows = mInputCalibration.take();
        for (const auto& [id, track] : mRegistry) {
            if (!track->armed.load(std::memory_order_relaxed)) continue;
            const int mode = track->inputMode.load(std::memory_order_relaxed);
            if (mode == kInputNone) continue;
            selectedChannels |= windows.route.channels == 1 || mode == kInputCh1 ? 1
                : mode == kInputCh2 ? 2 : 3;
        }
    }
    const auto result = InputCalibration::analyze(windows.route, {windows.quiet.data(), windows.quiet.size()},
                                                    {windows.performance.data(), windows.performance.size()}, selectedChannels);
    if (result.status != InputCalibration::Result::Status::Ok || inputCalibrationVersion() != version) return {};
    std::ostringstream out;
    out.imbue(std::locale::classic());
    out << std::fixed << std::setprecision(1) << windows.route.rate << " Hz, " << windows.route.channels << " channel(s)";
    if (!gapsChecked) out << "\nInput gaps could not be checked for the full calibration.";
    const auto level = [&](double value) {
        if (value > 0) out << 20 * std::log10(value) << " dBFS";
        else out << "digital silence";
    };
    for (size_t i = 0; i < result.channels.size(); ++i) {
        const auto& channel = result.channels[i];
        out << "\n\nChannel " << i + 1;
        if (!channel.selected) out << " (not selected for calibration advice)";
        out << "\nSignal: ";
        using Signal = InputCalibration::Signal;
        out << (channel.availability == Signal::Present ? "present" :
                channel.availability == Signal::Silent ? "silent or below detection" : "unavailable");
        out << "\nNoise floor: ";
        if (channel.noiseFloorDbfs) out << *channel.noiseFloorDbfs << " dBFS";
        else out << "unavailable";
        if (channel.signal.validSamples) {
            out << "\nPeak: "; level(channel.signal.peak);
            out << "\nRMS: "; level(channel.signal.rms);
            out << "\nHeadroom: ";
            if (std::isfinite(channel.signal.headroomDb())) out << channel.signal.headroomDb() << " dB";
            else out << "unbounded at digital silence";
            out << "\nClipped samples (quiet / performance): " << channel.quiet.clippedSamples << " / " << channel.signal.clippedSamples
                << "\nDC offset: " << 100 * channel.signal.dcOffset << "% of full scale";
        } else out << "\nPerformance measurements unavailable";
        out << "\nMains hum: ";
        if (!channel.humMeasured) out << "unavailable";
        else if (!channel.possible50Hz && !channel.possible60Hz) out << "no strong indication";
        else {
            if (channel.possible50Hz) out << "possible 50 Hz";
            if (channel.possible50Hz && channel.possible60Hz) out << ", ";
            if (channel.possible60Hz) out << "possible 60 Hz";
        }
        for (auto advice : channel.recommendations) out << "\n" << InputCalibration::recommendation(advice);
    }
    return inputCalibrationVersion() == version ? out.str() : std::string{};
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    mAudioDiagnostics.error(error);
    LOGE("stream error: %s", oboe::convertToText(error));
    // Oboe has already stopped and closed the stream, so there is no callback
    // left to advance mTicks or drain the input. Clearing the liveness state is
    // what unblocks everything that waits on it: the record thread's drain
    // condition (mInRaw), the retire list (mStreamsOpen), and the state poll.
    // Without it an unplug mid-record parks the main thread for seconds.
    mInRaw.store(nullptr, std::memory_order_release);
    mInputOpen.store(false, std::memory_order_release);
    mStreamsOpen.store(false, std::memory_order_release);
    noteStreamLoss();
}

void AudioEngine::noteStreamLoss() {
    if (!mDeviceLost.load(std::memory_order_acquire))
        mCalibrationLostVersion.store(inputCalibrationVersion(), std::memory_order_release);
    mCalibrationVersion.fetch_add(1, std::memory_order_acq_rel);
    mInputCalibration.interrupted();
    // Keep the captured frames and let the controller reopen the route.
    if (mRecCapture.exchange(false, std::memory_order_acq_rel)) {
        mRecEndReason.store(kRecEndRoute, std::memory_order_relaxed);
        mAudioDiagnostics.interrupted();
    }
    mRecStopTick.store(mTicks.load(std::memory_order_relaxed), std::memory_order_relaxed);
    mDeviceLost.store(true, std::memory_order_release);
    mTransport.store(kTransportStopped, std::memory_order_relaxed);
}

// -------------------------------------------------------------- metronome --

void AudioEngine::buildClickBuffersLocked() {
    // Short sine bursts with an exponential decay; the accent (bar start) is a
    // fifth up and a touch louder. The buffers are fixed capacity, so this
    // writes in place and publishes the live length.
    const int rate = mSampleRate.load(std::memory_order_relaxed);
    const int len = std::min(rate * 3 / 100, kMaxClickFrames);  // 30 ms
    mClickFrames.store(0, std::memory_order_release);
    const float twoPi = 6.28318530718f;
    for (int i = 0; i < len; ++i) {
        const float t = static_cast<float>(i) / static_cast<float>(rate);
        const float env = std::exp(-t * 180.0f);
        mClickAccent[i] = 0.5f * env * std::sin(twoPi * 1320.0f * t);
        mClickNormal[i] = 0.4f * env * std::sin(twoPi * 880.0f * t);
    }
    mClickFrames.store(len, std::memory_order_release);
}

void AudioEngine::renderClickInto(float* stereoOut, int frames, int64_t gridStart) {
    const int64_t fpb = mFramesPerBeat.load(std::memory_order_relaxed);
    const auto clickLen = static_cast<int64_t>(mClickFrames.load(std::memory_order_acquire));
    if (fpb <= 0 || clickLen == 0) return;
    const int bpb = std::max(1, mBeatsPerBar.load(std::memory_order_relaxed));
    // The grid is walked, not recomputed: one floor division and two modulos
    // for the whole burst instead of a 64-bit division per output sample. Floor
    // division, because count-in positions are negative.
    int64_t beat = gridStart / fpb;
    if (gridStart < 0 && beat * fpb != gridStart) --beat;
    int64_t rel = gridStart - beat * fpb;  // in [0, fpb)
    int barBeat = static_cast<int>(((beat % bpb) + bpb) % bpb);
    for (int i = 0; i < frames; ++i) {
        if (rel < clickLen) {
            const float s = (barBeat == 0 ? mClickAccent : mClickNormal)[rel];
            stereoOut[2 * i] += s;
            stereoOut[2 * i + 1] += s;
        }
        if (++rel >= fpb) {
            rel = 0;
            if (++barBeat >= bpb) barBeat = 0;
        }
    }
}

int64_t AudioEngine::loopTimelineOf(int64_t virtualPos, int64_t genOrigin) const {
    if (!mLoopEnabled.load(std::memory_order_acquire)) return virtualPos;
    const int64_t ls = mLoopStart.load(std::memory_order_relaxed);
    const int64_t le = mLoopEnd.load(std::memory_order_relaxed);
    if (le <= ls || genOrigin >= le || virtualPos < le) return virtualPos;
    return ls + (virtualPos - le) % (le - ls);
}

// --------------------------------------------------------------- callback --

// Runs regardless of transport state, so a take can never be lost to a
// playback stall.
void AudioEngine::captureInput(oboe::AudioStream* in, bool mayStart) {
    mInFramesThisBurst = 0;
    if (!in) {
        mInPeak[0].store(0.0f, std::memory_order_relaxed);
        mInPeak[1].store(0.0f, std::memory_order_relaxed);
        return;
    }

    if (mInDrainReadsLeft > 0) {
        // Discard the backlog that accumulated before the stream started, so
        // capture lines up with playback. A few reads per burst: the whole
        // allowance inside one callback blows the deadline outright.
        for (int i = 0; i < kDrainReadsPerBurst && mInDrainReadsLeft > 0; ++i) {
            --mInDrainReadsLeft;
            auto res = in->read(mInBuf.data(), kInBufFrames, 0);
            if (!res) inputReadError(res.error());
            if (!res || res.value() < kInBufFrames) {
                mInDrainReadsLeft = 0;  // caught up
                break;
            }
        }
        return;
    }

    auto res = in->read(mInBuf.data(), kInBufFrames, 0);
    if (!res) {
        inputReadError(res.error());
        return;
    }
    const int32_t got = res.value();
    if (got <= 0) {
        if (mSettleLeft <= 0 && mRecStartFrame.load(std::memory_order_relaxed) >= 0 &&
            mRecCapture.load(std::memory_order_relaxed)) mAudioDiagnostics.emptyRead();
        return;
    }
    mInFramesThisBurst = got;
    if (mSettleLeft <= 0 && mTransport.load(std::memory_order_relaxed) == kTransportStopped &&
        !mRecCapture.load(std::memory_order_relaxed)) {
        if (mHearsLive || mByHandLeft > 0 || mPreviewRT.load(std::memory_order_relaxed))
            mInputCalibration.monitoring();
        else
            mInputCalibration.offer(mInBuf.data(), got, mInBytesPerFrame);
    }

    float pl = 0.0f, pr = 0.0f;
    // Moved, the boost is followed instead of jumped to; at rest it is exact.
    const float gainTo = mInputGain.load(std::memory_order_relaxed);
    if (mInGainNow < 0.0f || std::fabs(mInGainNow - gainTo) < 1e-4f * gainTo) mInGainNow = gainTo;
    float inGain = mInGainNow;
    const bool gliding = inGain != gainTo;
    const bool fl = mInFormat == oboe::AudioFormat::Float;
    const int inCh = mInChannels.load(std::memory_order_relaxed);
    for (int32_t f = 0; f < got; ++f) {  // mono duplicated to both channels
        if (gliding) inGain += kSmooth * (gainTo - inGain);
        const uint8_t* frame = mInBuf.data() + f * mInBytesPerFrame;
        const float l = inGain * pcmSampleToFloat(frame, mInBytesPerSample, fl);
        const float r = inCh > 1 ? inGain * pcmSampleToFloat(frame + mInBytesPerSample,
                                                             mInBytesPerSample, fl)
                                 : l;
        mInFloat[2 * f] = l;
        mInFloat[2 * f + 1] = r;
        pl = std::max(pl, std::fabs(l));
        pr = std::max(pr, std::fabs(r));
    }
    mInGainNow = inGain;
    // Until it has settled the meter doesn't show the plug going in either.
    mInPeak[0].store(mSettleLeft > 0 ? 0.0f : pl, std::memory_order_relaxed);
    mInPeak[1].store(mSettleLeft > 0 ? 0.0f : pr, std::memory_order_relaxed);
    mMonitor.push(mInFloat.data(), got);

    if (!mRecCapture.load(std::memory_order_acquire)) return;
    if (mRecStartFrame.load(std::memory_order_relaxed) < 0) {
        // The first frame waits for the count-in and for playback to be
        // primed: capture that ran ahead of a playhead still standing still
        // would land the whole take late. Once running it never stops for a
        // playback stall.
        if (!mayStart) return;
        mRecStartFrame.store(mPlayhead.load(std::memory_order_relaxed),
                             std::memory_order_release);
    }
    // Count input frames, including any dropped by a full ring. Trim the
    // final burst before it reaches disk. UI polling cannot time a punch-out.
    const auto limit = mRecFrameLimit.load(std::memory_order_relaxed);
    const int64_t left = limit > 0 ? limit - mRecFramesCaptured.load(std::memory_order_relaxed)
        - mRecDropped.load(std::memory_order_relaxed) : got;
    const auto frames = static_cast<size_t>(std::clamp<int64_t>(left, 0, got));
    if (mAudioDiagnostics.active() && frames)
        mAudioDiagnostics.input(mInBuf.data(), frames, inCh, mInBytesPerSample, fl, mInFormat);
    if (mRecRing->write(mInBuf.data(), frames * mInBytesPerFrame)) {
        mRecFramesCaptured.fetch_add(static_cast<int64_t>(frames), std::memory_order_relaxed);
    } else {
        mRecDropped.fetch_add(static_cast<int64_t>(frames), std::memory_order_relaxed);
        mAudioDiagnostics.overflow(frames);
    }
    if (pl == 0.0f && pr == 0.0f) mRecSilent.fetch_add(static_cast<int64_t>(frames), std::memory_order_relaxed);
    else mRecSilent.store(0, std::memory_order_relaxed);
    if (limit > 0 && left <= got) {
        mRecStopTick.store(mTicks.load(std::memory_order_relaxed), std::memory_order_relaxed);
        if (mRecCapture.exchange(false, std::memory_order_acq_rel)) {
            int expected = kTransportRecording;
            mTransport.compare_exchange_strong(expected, kTransportStopped, std::memory_order_release);
        }
    }
}

void AudioEngine::inputReadError(oboe::Result error) {
    mInputCalibration.interrupted();
    if (error != oboe::Result::ErrorDisconnected || !mWroteInputLoss)
        mAudioDiagnostics.error(error);
    if (error == oboe::Result::ErrorDisconnected && !mWroteInputLoss) {
        mWroteInputLoss = true;
        noteStreamLoss();
    }
}

// What is about to be played, looked at but not taken: a stop goes on from
// there the next time, and a jump throws it away. Before the seek is adopted,
// which is when the disk thread may empty the rings.
void AudioEngine::keepTails(int frames) {
    const int n = std::min(frames, kFadeOut);
    TrackArray* arr = mTracksRT.load(std::memory_order_acquire);
    for (auto* tr : arr->tracks) {
        if (!tr->ring || tr->owed > 0) continue;
        tr->tailFrames = static_cast<int>(tr->ring->peek(reinterpret_cast<uint8_t*>(tr->tail.data()), static_cast<size_t>(n) * 8) / 8);
        const float g = tr->ownGate;
        for (int i = 0; i < tr->tailFrames; ++i) {
            const float left = g * static_cast<float>(tr->tailFrames - 1 - i) / static_cast<float>(tr->tailFrames);
            tr->tail[2 * i] *= left;
            tr->tail[2 * i + 1] *= left;
        }
    }
}

void AudioEngine::adoptSeek(uint64_t gen) {
    if (gen != mCbGen) {
        mCbGen = gen;
        mPosition = {mPendingSeek.load(std::memory_order_relaxed)};
        if (mLoopEnabled.load(std::memory_order_acquire)) {
            const auto end = mLoopEnd.load(std::memory_order_relaxed);
            if (mPosition.frame < end) {
                mPosition.start = mLoopStart.load(std::memory_order_relaxed);
                mPosition.end = end;
            }
        }
        mPlayhead.store(mPosition.frame, std::memory_order_release);
        // Tells the disk thread this callback will no longer pop the rings,
        // making the flush handoff safe.
        mCbGenSeen.store(gen, std::memory_order_release);
        for (auto* tr : mTracksRT.load(std::memory_order_acquire)->tracks) tr->owed = 0;
    }
}

void AudioEngine::letGoOfOldChain(TrackRT& tr) {
    if (tr.oldChain) tr.oldChain->held.store(false, std::memory_order_release);
    tr.oldChain = nullptr;
    tr.swapping = false;
}

// Another chain is started on beside the one that runs. One at a time: what
// comes in between waits, and only the last of it is ever heard.
void AudioEngine::adoptChain(TrackRT& tr) {
    if (tr.swapping) return;
    EffectChain* const want = tr.chain.load(std::memory_order_acquire);
    if (want == tr.nowChain) {
        tr.newHere = false;
        return;
    }
    if (want) want->held.store(true, std::memory_order_release);
    tr.oldChain = tr.nowChain;
    tr.nowChain = want;
    if (tr.newHere) {
        tr.newHere = false;
        letGoOfOldChain(tr);
        return;
    }
    tr.swapping = true;
    tr.swapAt = 0;
    tr.swapWarm = kSwapWarm + (want ? want->lateness() : 0);
}

void AudioEngine::runChain(TrackRT& tr, float* buf, int frames, const MixClock& clock, bool rolling, bool voices) {
    auto run = [&](EffectChain* chain, float* x) {
        if (!chain) return;
        clock.spans(frames, [&](int offset, int count, int64_t at) {
            chain->process(x + 2 * offset, count, rolling ? std::max<int64_t>(0, at) : -1,
                           voices ? mSung.data() + offset : nullptr);
        });
    };
    if (tr.swapping) std::copy_n(buf, 2 * static_cast<size_t>(frames), mSwapBuf.data());
    run(tr.nowChain, buf);
    if (!tr.swapping) return;
    run(tr.oldChain, mSwapBuf.data());
    for (int i = 0; i < frames; ++i) {
        const float w = std::clamp(static_cast<float>(tr.swapAt + i - tr.swapWarm) / static_cast<float>(kSwapFade), 0.0f, 1.0f);
        buf[2 * i] = mSwapBuf[2 * i] + (buf[2 * i] - mSwapBuf[2 * i]) * w;
        buf[2 * i + 1] = mSwapBuf[2 * i + 1] + (buf[2 * i + 1] - mSwapBuf[2 * i + 1]) * w;
    }
    tr.swapAt += frames;
    if (tr.swapAt >= tr.swapWarm + kSwapFade) letGoOfOldChain(tr);
}

// The last thing that happens to the sound.
void AudioEngine::levelOutput(float* out, int frames) {
    mGuard.run(out, frames);
    const float to = mHush.load(std::memory_order_acquire) ? 0.0f : 1.0f;
    if (mOutGate == to && to == 1.0f) return;
    constexpr float step = 1.0f / kHush;
    for (int i = 0; i < frames; ++i) {
        mOutGate = to > mOutGate ? std::min(to, mOutGate + step) : std::max(to, mOutGate - step);
        out[2 * i] *= mOutGate;
        out[2 * i + 1] *= mOutGate;
    }
    if (mOutGate == 0.0f && to == 0.0f) mHushed.store(true, std::memory_order_release);
}

// The smoother is per-track state, so this owns the read-modify-write of it.
float AudioEngine::applyFaderPanMeter(TrackRT& tr, const float* in, float* out, int frames,
                                      float gain, float pan) {
    const PanGains target = panGains(gain, pan);
    float sl = tr.smoothL, sr = tr.smoothR;
    float peak = 0.0f;
    for (int i = 0; i < frames; ++i) {
        sl += kSmooth * (target.l - sl);
        sr += kSmooth * (target.r - sr);
        const float l = in[2 * i] * sl;
        const float r = in[2 * i + 1] * sr;
        out[2 * i] = l;
        out[2 * i + 1] = r;
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
    }
    tr.smoothL = sl;
    tr.smoothR = sr;
    return peak;
}

// Runs even when stopped, because armed tracks meter their input and (with
// monitor on) pass it through to the output.
void AudioEngine::mixTracks(int frames, bool rolling, bool taking, bool inputLive) {
    std::memset(mMixBuf.data(), 0, sizeof(float) * 2 * frames);
    TrackArray* arr = mTracksRT.load(std::memory_order_acquire);
    auto& graph = arr->graph;
    mPosition.rolling = rolling;
    // By the transport this burst began with, too: the end of a take switches
    // the capture off a moment before the transport, and the old take under it
    // must not come up for that moment.
    const bool capturing = taking || (mRecCapture.load(std::memory_order_relaxed) &&
                                      mRecStartFrame.load(std::memory_order_relaxed) >= 0);

    // Everything lands ahead of the chain, so that a sample or a voice plays
    // through its track's effects: first what the song plays, clips and hits,
    // held back until the track with the slowest effects is there too; then
    // what is played or sung right now, which waits for nobody. Then each
    // chain and fader.
    MixGraph::Latency latency;
    for (size_t i = 0; i < arr->tracks.size(); ++i) {
        auto* tr = arr->tracks[i];
        auto& n = graph[i];
        n.mute = tr->mute.load(std::memory_order_relaxed);
        n.solo = tr->solo.load(std::memory_order_relaxed);
        adoptChain(*tr);
#ifdef __EMSCRIPTEN__
        latency.add(n.bus(), DesktopFx::delay(tr->id, tr->nowChain ? tr->nowChain->lateness() : 0));
#else
        if (tr->nowChain) latency.add(n.bus(), tr->nowChain->lateness());
#endif
    }
    graph.paths();
    mSlowest = latency.total();
    auto waits = [&](TrackRT* tr, bool bus) {
#ifdef __EMSCRIPTEN__
        return latency.wait(bus, DesktopFx::delay(tr->id, tr->nowChain ? tr->nowChain->lateness() : 0));
#else
        return latency.wait(bus, tr->nowChain ? tr->nowChain->lateness() : 0);
#endif
    };
    auto into = [arr, &graph](int trackId) -> float* {
        for (size_t i = 0; i < arr->tracks.size(); ++i)
            if (arr->tracks[i]->id == trackId && !graph[i].bus()) return graph[i].buffer;
        return nullptr;
    };

    mVoices.adopt(mSamplesRT.load(std::memory_order_acquire));
    float inPeaks[kMaxMeters] = {};
    for (size_t i = 0; i < arr->tracks.size(); ++i) {
        auto* tr = arr->tracks[i];
        if (graph[i].bus()) {
            std::fill_n(tr->scratch.data(), 2 * frames, 0.0f);
            continue;
        }
        auto* dst = reinterpret_cast<uint8_t*>(tr->scratch.data());
        const size_t wantBytes = static_cast<size_t>(frames) * 8;
        if (rolling) {
            // Behind after a ring ran dry: caught up with as soon as it can be.
            const bool wasDry = tr->owed > 0;
            if (wasDry) tr->owed -= static_cast<int64_t>(tr->ring->skip(static_cast<size_t>(tr->owed) * 8) / 8);
            const size_t got = tr->owed > 0 ? 0 : tr->ring->read(dst, wantBytes);
            if (got < wantBytes) {
                std::memset(dst + got, 0, wantBytes - got);
                const int had = static_cast<int>(got / 8), over = std::min(had, kFadeOut);
                for (int i = 0; i < over; ++i) {
                    const float g = static_cast<float>(i) / static_cast<float>(over);
                    tr->scratch[2 * (had - 1 - i)] *= g;
                    tr->scratch[2 * (had - 1 - i) + 1] *= g;
                }
                tr->owed += frames - had;
                if (!wasDry) mRingsDry.fetch_add(1, std::memory_order_relaxed);
            }
            if (mFadeInAt < kFadeIn || (wasDry && tr->owed == 0)) {
                const int from = wasDry ? 0 : mFadeInAt;
                for (int i = 0; i < frames && from + i < kFadeIn; ++i) {
                    const float g = static_cast<float>(from + i) / kFadeIn;
                    tr->scratch[2 * i] *= g;
                    tr->scratch[2 * i + 1] *= g;
                }
            }
        } else {
            std::memset(dst, 0, wantBytes);  // rings stay primed for play
        }
        const float gate = capturing && tr->armed.load(std::memory_order_relaxed) &&
                                           tr->inputMode.load(std::memory_order_relaxed) != kInputNone
                                   ? 0.0f
                                   : 1.0f;
        if (rolling && (gate != 1.0f || tr->ownGate != 1.0f)) {
            float g = tr->ownGate;
            for (int i = 0; i < frames; ++i) {
                g += kSmooth * (gate - g);
                tr->scratch[2 * i] *= g;
                tr->scratch[2 * i + 1] *= g;
            }
            tr->ownGate = std::fabs(g - gate) < 1e-4f ? gate : g;
        }
        for (int i = 0; i < 2 * std::min(tr->tailFrames, frames); ++i) tr->scratch[i] += tr->tail[i];
        tr->tailFrames = 0;
    }
    if (rolling) mFadeInAt = std::min(kFadeIn, mFadeInAt + frames);
    scheduleHits(frames, rolling);
    mVoices.render(frames, into, VoicePool::Which::Song);
    // What the voices sing, before they wait, so whatever makes room for them
    // is never late. Only what is on the timeline: a take being sung now would
    // move the beat in the singer's ears.
    std::fill_n(mSung.data(), frames, 0.0f);
    for (size_t index = 0; index < arr->tracks.size(); ++index) {
        auto* tr = arr->tracks[index];
        if (graph[index].bus() || !graph[index].audible || !tr->voice.load(std::memory_order_relaxed)) continue;
        for (int i = 0; i < frames; ++i) mSung[i] += 0.5f * (tr->scratch[2 * i] + tr->scratch[2 * i + 1]);
    }

    mHearsLive = false;
    for (size_t trackIdx = 0; trackIdx < arr->tracks.size(); ++trackIdx) {
        if (graph[trackIdx].bus()) continue;
        auto* tr = arr->tracks[trackIdx];
        tr->hold.run(tr->scratch.data(), frames, waits(tr, false));
        const bool armed = tr->armed.load(std::memory_order_relaxed);
        const int mode = tr->inputMode.load(std::memory_order_relaxed);
        float inPeak = 0.0f;
        if (armed && mode != kInputNone && inputLive) {
            inPeak = mode == kInputCh2   ? mInPeak[1].load(std::memory_order_relaxed)
                     : mode == kInputCh1 ? mInPeak[0].load(std::memory_order_relaxed)
                                         : std::max(mInPeak[0].load(std::memory_order_relaxed),
                                                    mInPeak[1].load(std::memory_order_relaxed));
        }
        const bool hears = inputLive && mSettleLeft <= 0 && hearsLive(*tr);
        if (hears) tr->hearMode = mode;
        mHearsLive = mHearsLive || hearsLive(*tr);
        if (hears || tr->hearGate > 0.0f) {
            // The paced copy, exactly `frames` long: what the mic handed
            // over this burst (mInFloat) can be none of it or twice it.
            const float to = hears ? 1.0f : 0.0f;
            const int from = tr->hearMode;
            float g = tr->hearGate;
            for (int i = 0; i < frames; ++i) {
                // Ch1 and stereo both take the left sample; ch2 takes the
                // right. Mirror image for the right output.
                const float l = from == kInputCh2 ? mMonFloat[2 * i + 1] : mMonFloat[2 * i];
                const float r = from == kInputCh1 ? mMonFloat[2 * i] : mMonFloat[2 * i + 1];
                if (g != to) g += kSmooth * (to - g);
                tr->scratch[2 * i] += l * g;
                tr->scratch[2 * i + 1] += r * g;
            }
            tr->hearGate = std::fabs(g - to) < 1e-4f ? to : g;
        }

        if (trackIdx < kMaxMeters) inPeaks[trackIdx] = inPeak;
    }

    SampleTrigger trig;
    while (mTriggers.read(reinterpret_cast<uint8_t*>(&trig), sizeof trig) == sizeof trig) {
        if (trig.velocity < 0.0f) mVoices.release(trig.index);
        else mVoices.start(trig.index, trig.velocity, 0, true);
        mByHandLeft = kPlayedByHand;
    }
    mVoices.render(frames, into, VoicePool::Which::Live);

    const SampleBank* const bank = mVoices.bank();
    ScratchDeck::Event turn;
    while (mDeck.readyForInput(bank) &&
           mDeckEvents.read(reinterpret_cast<uint8_t*>(&turn), sizeof turn) == sizeof turn) {
        mDeck.take(turn, bank);
    }
    if (mDeck.active()) {
        mByHandLeft = kPlayedByHand;
        mDeck.render(bank, into(mDeck.track()), frames);
    }

    if (LiveSource* live = mLive.load(std::memory_order_acquire); live && live->active()) {
        mByHandLeft = kPlayedByHand;
        // Its track gone, it still has to be emptied: straight to the mix.
        float* const own = into(mLiveTrack.load(std::memory_order_relaxed));
        live->mixInto(own ? own : mMixBuf.data(), frames);
    }

    for (bool bus : {false, true}) {
        if (bus) mDirectHold.run(mMixBuf.data(), frames, latency.buses);
        const int inputDelay = bus ? latency.sources : 0;
        const MixClock fader = mPosition.behind(bus ? latency.total() : latency.sources);
        for (size_t i = 0; i < arr->tracks.size(); ++i) {
            auto& n = graph[i];
            if (n.bus() != bus) continue;
            auto* tr = arr->tracks[i];
            const int wait = waits(tr, bus);
            // Source holds precede live input above. A bus gets its input
            // only after all the source faders and sends have run.
            if (bus) tr->hold.run(n.buffer, frames, wait);
            if (tr->nowChain || tr->swapping)
                runChain(*tr, n.buffer, frames, mPosition.behind(inputDelay + wait), rolling, true);
#ifdef __EMSCRIPTEN__
            DesktopFx::process(tr->id, n.buffer, frames, tr->nowChain ? tr->nowChain->lateness() : 0,
                rolling ? int(mPosition.frame - wait) : INT32_MIN, int(mPosition.start), int(mPosition.end));
#endif
            const float peak = MixGraph::mix(n, mMixBuf.data(), frames, fader,
                tr->gain.load(std::memory_order_relaxed), tr->pan.load(std::memory_order_relaxed),
                &tr->fader, kSmooth);

            // Armed tracks still show input with the fader down or monitoring off.
            if (i < kMaxMeters) {
                mMeterSlots[i].id.store(tr->id, std::memory_order_relaxed);
                mMeterSlots[i].peak.store(std::max(peak, inPeaks[i]), std::memory_order_relaxed);
            }
        }
    }
    mMeterCount.store(static_cast<int>(std::min<size_t>(kMaxMeters, arr->tracks.size())), std::memory_order_release);
}

void AudioEngine::scheduleHits(int frames, bool rolling) {
    if (rolling) {
        if (const HitList* hl = mHitsRT.load(std::memory_order_acquire)) {
            mPosition.spans(frames, [&](int offset, int count, int64_t at) {
                mVoices.startHits(*hl, at, count, offset);
            });
        }
    }

    const HitList* pv = mPreviewRT.load(std::memory_order_acquire);
    if (pv != mCbPreview) {
        // A replacement keeps the running position; a fresh start begins at 0.
        if (!mCbPreview || !pv) mPreviewPos = pv ? -std::max<int64_t>(0, pv->lead) : 0;
        mCbPreview = pv;
    }
    if (!pv || pv->loopFrames <= 0 ||
        mTransport.load(std::memory_order_relaxed) != kTransportStopped) {
        mPreviewPosPub.store(-1, std::memory_order_relaxed);
        return;
    }
    int64_t pos = mPreviewPos < 0 ? mPreviewPos : mPreviewPos % pv->loopFrames;
    mPreviewFrom = pos;
    int done = 0;
    if (pos < 0) {
        done = static_cast<int>(std::min<int64_t>(frames, -pos));
        pos += done;
    }
    while (done < frames) {
        const int n = static_cast<int>(std::min<int64_t>(frames - done, pv->loopFrames - pos));
        mVoices.startHits(*pv, pos, n, done);
        done += n;
        pos = (pos + n) % pv->loopFrames;
    }
    mPreviewPos = pos;
    // -1 is no preview; what is left of the lead-in counts up to it from below.
    mPreviewPosPub.store(pos < 0 ? pos - 1 : pos, std::memory_order_relaxed);
}

// The click of a pattern that is being played in: on its own beats and bars,
// which need not be the song's.
void AudioEngine::renderPreviewClick(float* stereoOut, int frames) {
    const HitList* pv = mCbPreview;
    const auto clickLen = static_cast<int64_t>(mClickFrames.load(std::memory_order_acquire));
    if (!pv || pv->clickFrames < 1.0 || pv->loopFrames <= 0 || clickLen == 0) return;
    const int bar = std::max(1, pv->clicksPerBar);
    int64_t pos = mPreviewFrom;
    for (int i = 0; i < frames; ++i) {
        const auto beat = static_cast<int64_t>(std::floor((static_cast<double>(pos) + 0.5) / pv->clickFrames));
        const int64_t rel = pos - std::llround(static_cast<double>(beat) * pv->clickFrames);
        if (rel >= 0 && rel < clickLen && (pos < 0 || pv->clickAlong)) {
            const float s = (((beat % bar) + bar) % bar == 0 ? mClickAccent : mClickNormal)[rel];
            stereoOut[2 * i] += s;
            stereoOut[2 * i + 1] += s;
        }
        if (++pos >= pv->loopFrames) pos = 0;
    }
}

void AudioEngine::advancePlayhead(int frames) {
    mPosition.frame += frames;
    int64_t ph = mPosition.frame;
    if (mPosition.end > mPosition.start && ph >= mPosition.end)
        ph = mPosition.start + (ph - mPosition.end) % (mPosition.end - mPosition.start);
    mPlayhead.store(ph, std::memory_order_release);
}

namespace {
int countXRuns(oboe::ResultWithValue<int32_t> value, int32_t& seen,
               std::atomic<int64_t>& total, std::atomic<bool>& available) {
    if (!value) return 0;
    if (seen < 0) available.store(true, std::memory_order_relaxed);
    const int32_t now = value.value();
    const int32_t added = seen >= 0 && now > seen ? now - seen : 0;
    seen = now;
    if (added) total.fetch_add(added, std::memory_order_relaxed);
    return added;
}
}

// Every 8 bursts: counts the dropouts the device reports, gives the speaker
// buffer one more burst for them, and fits it to whether anybody hears
// themselves. Neither call blocks or allocates.
void AudioEngine::tuneOutput(oboe::AudioStream* out, oboe::AudioStream* in, int frames) {
    mByHandLeft = std::max<int64_t>(0, mByHandLeft - frames);
    if (!out || --mTuneCountdown > 0) return;
    mTuneCountdown = 8;
    const int outXruns = countXRuns(out->getXRunCount(), mOutputXRunsSeen, mOutXRunsPub, mOutXRunsAvailable);
    const int inXruns = in && mInputXrunsTrustworthy ? countXRuns(in->getXRunCount(), mInputXRunsSeen, mInXRunsPub, mInXRunsAvailable) : 0;
    if (mAudioDiagnostics.active())
        mAudioDiagnostics.xruns(inXruns, outXruns, mInXRunsAvailable.load(std::memory_order_relaxed));
    const bool late = outXruns > 0;
    // Additional speaker buffering only addresses output underruns.
    if (late && mOutGate >= 1.0f) mExtraBursts = std::min(mExtraBursts + 1, kMostExtraBursts);
    const int32_t want = bufferFor(mHearsLive || mByHandLeft > 0);
    if (want <= 0 || want == mOutBufferFrames) return;
    // The delay a take is placed by stays what it was when it began, but for a dropout.
    if (!late && mRecCapture.load(std::memory_order_relaxed)) return;
    if (want == mOutBufferAsked) return;  // the device has given what it gives
    mOutBufferAsked = want;
    auto set = out->setBufferSizeInFrames(want);
    if (set) mOutBufferFrames = set.value();
    mOutBufferPub.store(mOutBufferFrames, std::memory_order_relaxed);
    mOutExtraPub.store(std::max(0, mOutBufferFrames - 2 * mOutBurst), std::memory_order_relaxed);
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream* stream, void* audioData,
                                                   int32_t numFrames) {
    // Claims this thread as the real-time one on the first burst, and makes any
    // allocation or free reached from here an abort, the helpers below included,
    // since the scope lives for the whole burst. See RtCheck.h.
    PAW_ASSERT_RT();
    PAW_RT_SCOPE();
    AudioDiagnostics::Callback diagnostics(mAudioDiagnostics, numFrames);
    if (!mFpuConfigured) {  // first burst on this callback thread
        enableFlushToZero();
        mFpuConfigured = true;
    }
    float* out = static_cast<float*>(audioData);
    std::memset(out, 0, sizeof(float) * 2 * numFrames);
    const uint64_t tick = mTicks.fetch_add(1, std::memory_order_release);
    mProbe.beginBurst(tick);

    // Count-in: while frames remain, capture and the playhead hold and only
    // the click sounds. A remainder smaller than this burst collapses to zero
    // (the count-in shortens by <1 burst rather than splitting the burst).
    //
    // The transport is read before it: whoever starts the song sets the
    // count-in first and the transport last. The other way round, a start
    // that fell between the two reads would roll, or capture, for a burst
    // before the count-in was seen.
    const int transport = mTransport.load(std::memory_order_acquire);
    int64_t countdown = mCountdown.load(std::memory_order_acquire);
    if (countdown > 0 && countdown < numFrames) {
        mCountdown.store(0, std::memory_order_relaxed);
        countdown = 0;
    }

    const int frames = std::min(numFrames, static_cast<int32_t>(kMaxBurst));
    const uint64_t gen = mSeekGen.load(std::memory_order_acquire);
    const bool cut = mWasRolling && (transport == kTransportStopped || gen != mCbGen || countdown > 0);
    if (cut) keepTails(frames);

    // The seek is adopted first, so a take started right after one begins at
    // the new position and not at the one it left.
    adoptSeek(gen);
    const bool primed = mPrimedGen.load(std::memory_order_acquire) == gen;
    mInputReader.store(true);
    oboe::AudioStream* in = mInRaw.load();
    // A take waits for a microphone that was only just opened, and so does the
    // song under it: the two begin together.
    const bool settled = !in || mSettleLeft <= 0;
    const bool waits = transport == kTransportRecording && !settled &&
                       mRecStartFrame.load(std::memory_order_relaxed) < 0;
    captureInput(in, countdown == 0 && primed && !waits && transport == kTransportRecording);
    if (in && mSettleLeft > 0) mSettleLeft -= frames;

    const bool rolling = transport != kTransportStopped && primed && countdown == 0 && !waits;
    // From the very top nothing was cut off, so nothing has to come in softly.
    if (rolling && (!mWasRolling || cut)) mFadeInAt = mPosition.frame == 0 ? kFadeIn : 0;
    if (in) {
        mMonitor.pull(mMonFloat.data(), frames);
        const MonitorFifo::Stats& ms = mMonitor.stats();
        if (mAudioDiagnostics.active())
            mAudioDiagnostics.monitor(ms.underruns - mMonUnderrunsPub.load(std::memory_order_relaxed),
                                      ms.skips - mMonSkipsPub.load(std::memory_order_relaxed));
        mMonUnderrunsPub.store(ms.underruns, std::memory_order_relaxed);
        mMonSkipsPub.store(ms.skips, std::memory_order_relaxed);
        mMonCushionPub.store(ms.cushion, std::memory_order_relaxed);
        mMonFillPub.store(ms.fill, std::memory_order_relaxed);
    }
#ifdef __EMSCRIPTEN__
    DesktopFx::Read vstRead;
#endif
    mixTracks(frames, rolling, transport == kTransportRecording, in != nullptr);
    mWasRolling = rolling;

    // Master bus: its own chain and control surface.
    adoptChain(mMaster);
    const EffectChain* masterChain = mMaster.nowChain;
    if (masterChain || mMaster.swapping)
        runChain(mMaster, mMixBuf.data(), frames, mPosition.behind(mSlowest), rolling, false);
#ifdef __EMSCRIPTEN__
    DesktopFx::process(-1, mMixBuf.data(), frames, masterChain ? masterChain->lateness() : 0);
#endif
    const float masterGain = mMaster.mute.load(std::memory_order_relaxed)
                                     ? 0.0f
                                     : mMaster.gain.load(std::memory_order_relaxed);
    mMasterPeak.store(applyFaderPanMeter(mMaster, mMixBuf.data(), out, frames, masterGain,
                                         mMaster.pan.load(std::memory_order_relaxed)),
                      std::memory_order_relaxed);

    // Metronome, post-master so faders can't swallow it. During count-in the
    // click always sounds; while rolling it follows the toggle. Grid positions
    // are timeline frames, negative in count-in.
    std::memset(mClickBuf.data(), 0, sizeof(float) * 2 * static_cast<size_t>(frames));
    bool clicks = false;
    int64_t clickAt = 0;
    if (transport != kTransportStopped) {
        const int64_t ph = mPlayhead.load(std::memory_order_relaxed);
        if (countdown > 0) {
            renderClickInto(mClickBuf.data(), frames, ph - countdown);
            mCountdown.store(countdown - frames, std::memory_order_release);
            clicks = true;
            clickAt = ph - countdown + frames;
        } else if (rolling && mClickEnabled.load(std::memory_order_relaxed)) {
            mPosition.spans(frames, [&](int offset, int count, int64_t at) {
                renderClickInto(mClickBuf.data() + 2 * offset, count, at);
                clickAt = at + count;
            });
            clicks = true;
        }
    } else {
        renderPreviewClick(mClickBuf.data(), frames);
    }
    if (mClickWas && !clicks) {  // stopped in the middle of one
        const int n = std::min(frames, kFadeOut);
        std::fill_n(mSwapBuf.data(), 2 * static_cast<size_t>(n), 0.0f);
        renderClickInto(mSwapBuf.data(), n, mClickAt);
        for (int i = 0; i < n; ++i) {
            const float g = static_cast<float>(n - 1 - i) / static_cast<float>(n);
            mClickBuf[2 * i] += mSwapBuf[2 * i] * g;
            mClickBuf[2 * i + 1] += mSwapBuf[2 * i + 1] * g;
        }
    }
    mClickWas = clicks;
    mClickAt = clickAt;
#ifdef __EMSCRIPTEN__
    mClickHold.run(mClickBuf.data(), frames, mSlowest + DesktopFx::delay(-1, masterChain ? masterChain->lateness() : 0));
#else
    mClickHold.run(mClickBuf.data(), frames, mSlowest + (masterChain ? masterChain->lateness() : 0));
#endif
    for (int i = 0; i < 2 * frames; ++i) out[i] += mClickBuf[i];
    levelOutput(out, frames);

    if (in && transport == kTransportStopped)
        mProbe.process(out, frames, mInFloat.data(), mInFramesThisBurst);

    // The take's first frame was read at the top of this very burst, so the two
    // files begin together and what is played now can only be heard later.
    if (mKeepPlayed.load(std::memory_order_relaxed) && mRecCapture.load(std::memory_order_acquire) &&
        mRecStartFrame.load(std::memory_order_relaxed) >= 0 &&
        !mPlayedRing->write(reinterpret_cast<const uint8_t*>(out), static_cast<size_t>(numFrames) * 2 * sizeof(float)))
        mPlayedBroken.store(true, std::memory_order_relaxed);

    if (rolling) advancePlayhead(frames);
    tuneOutput(stream, in, frames);
    mInputReader.store(false);
    return oboe::DataCallbackResult::Continue;
}

// -------------------------------------------------------------- disk loop --

void AudioEngine::diskLoop() {
    raiseServicePriority();
    TimelineRenderer renderer;
    std::vector<float> chunk(static_cast<size_t>(kChunkFrames) * 2);
    std::array<float, static_cast<size_t>(kFadeIn) * 2> seam{};
    std::vector<ClipRef> clips;
    std::vector<std::string> referenced;  // scratch for the renderer's retain
    // Held across wakes and rebuilt only when the registry changes, so an idle
    // loop allocates nothing.
    std::vector<std::shared_ptr<TrackRT>> tracks;
    uint64_t seenRegistry = 0;
    uint64_t diskGen = 0;
    int64_t diskSongGen = mSongGen.load(std::memory_order_relaxed);
    bool ringsFull = true;
    bool waitsForCallback = false;  // something is retired and still in use

    constexpr size_t chunkBytes = sizeof(float) * 2 * kChunkFrames;

    while (!mQuit.load(std::memory_order_acquire)) {
        {
            // Every path that creates work here writes under mControlMutex and
            // sets mDiskWake, so no wake can slip between the check and the
            // wait. (onErrorAfterClose writes outside the lock, but it only ever
            // removes work.) The timeout is a fallback, not the mechanism.
            auto haveWork = [&] {
                return mQuit.load(std::memory_order_relaxed) || mDiskWake || !ringsFull ||
                       !mRetired.empty() ||
                       mTransport.load(std::memory_order_relaxed) != kTransportStopped ||
                       mSeekGen.load(std::memory_order_relaxed) != diskGen ||
                       mPrimedGen.load(std::memory_order_relaxed) != diskGen;
            };
            std::unique_lock<std::mutex> lock(mControlMutex);
            mDiskCv.wait_for(lock, std::chrono::milliseconds(kIdleWaitMs), haveWork);
            mDiskWake = false;
            drainRetiredLocked(false);
            waitsForCallback = !mRetired.empty();
            const uint64_t registry = mRegistryVersion.load(std::memory_order_relaxed);
            if (registry != seenRegistry) {
                seenRegistry = registry;
                tracks.clear();
                tracks.reserve(mRegistry.size());
                // A return gets its audio from the mix graph, never from disk.
                for (auto& [id, tr] : mRegistry) if (!tr->routing->bus) tracks.push_back(tr);
            }
        }
        if (mQuit.load(std::memory_order_acquire)) break;

        // A new song wipes the renderer whole: none of the closed song's takes
        // can be referenced by the one that just opened, and open file handles
        // would keep deleted takes audible.
        const int64_t songGen = mSongGen.load(std::memory_order_relaxed);
        if (songGen != diskSongGen) {
            diskSongGen = songGen;
            renderer.clear();
        }

        const uint64_t gen = mSeekGen.load(std::memory_order_acquire);
        if (gen != diskGen) {
            // Consumer handoff: don't flush until the callback has adopted
            // this generation (it might still be popping the previous burst),
            // or is provably not running (ticks frozen / streams closed).
            const uint64_t t0 = mTicks.load(std::memory_order_acquire);
            for (int i = 0; i < 50; ++i) {
                if (mCbGenSeen.load(std::memory_order_acquire) >= gen) break;
                if (i >= 10 && mTicks.load(std::memory_order_acquire) == t0) break;
                sleepMs(1);
            }
            const int64_t pos = mPendingSeek.load(std::memory_order_relaxed);
            for (auto& tr : tracks) {
                tr->ring->discardAll();
                tr->renderPos = pos;
            }
            mDiskGenOrigin = pos;
            diskGen = gen;

            // A bump is the one moment the clip lists can have changed, so it
            // is where the renderer's caches get scoped back to what the song
            // still references: take handles for deleted clips are released (a
            // long session would otherwise trend toward EMFILE), and a take
            // that failed to open once is retried rather than staying silent
            // for the life of the process.
            referenced.clear();
            {
                std::lock_guard<std::mutex> lock(mControlMutex);
                for (auto& tr : tracks)
                    for (const ClipRef& c : tr->clips) referenced.push_back(c.path);
            }
            renderer.retain(referenced);
        }

        // Two-stage fill. Until this generation is primed every track only has
        // to reach kMinPrimeBytes, so playback resumes after ~170 ms instead of
        // a full 682 ms ring per track; the passes after that top the rings up.
        const bool primed = mPrimedGen.load(std::memory_order_relaxed) == diskGen;
        bool aborted = false;
        bool allMin = true;
        ringsFull = true;
        for (auto& tr : tracks) {
            const size_t target = primed ? tr->ring->capacity() : kMinPrimeBytes;
            // The clips are copied only when there is something to read for them.
            if (tr->ring->freeSpace() >= chunkBytes && tr->ring->availableToRead() < target) {
                std::lock_guard<std::mutex> lock(mControlMutex);
                clips = tr->clips;
            }
            while (tr->ring->freeSpace() >= chunkBytes &&
                   tr->ring->availableToRead() < target) {
                // A seek or edit arriving mid-fill makes the rest of this pass
                // useless; give it up between chunks.
                if (mSeekGen.load(std::memory_order_acquire) != diskGen) {
                    aborted = true;
                    break;
                }
                // renderPos is a virtual (monotonic) position; with a loop
                // active it maps back into the region, and a chunk straddling
                // the wrap renders in segments so the ring never sees a seam.
                int filled = 0;
                while (filled < kChunkFrames) {
                    const int64_t tl = loopTimelineOf(tr->renderPos + filled, mDiskGenOrigin);
                    int seg = kChunkFrames - filled;
                    // Acquire on the flag first, then the bounds: setLoop
                    // publishes in that order (disable, move, enable), and
                    // reading the end first can pair it with a new start.
                    const bool looping = mLoopEnabled.load(std::memory_order_acquire);
                    const int64_t le = mLoopEnd.load(std::memory_order_relaxed);
                    if (looping && tl < le && mDiskGenOrigin < le) {
                        seg = static_cast<int>(
                                std::min<int64_t>(seg, le - tl));
                    }
                    float* const to = chunk.data() + filled * 2;
                    renderer.render(clips, tl, seg, to);
                    // Around the loop the song runs on past its end for a
                    // moment while the beginning comes in: no click where they
                    // meet, and a loop that fits is not changed by it.
                    const int64_t ls = mLoopStart.load(std::memory_order_relaxed);
                    if (looping && tr->renderPos + filled >= le && mDiskGenOrigin < le && tl >= ls && tl < ls + kFadeIn) {
                        const int n = static_cast<int>(std::min<int64_t>(seg, ls + kFadeIn - tl));
                        renderer.render(clips, le + (tl - ls), n, seam.data());
                        for (int i = 0; i < n; ++i) {
                            const float w = static_cast<float>(tl - ls + i + 1) / static_cast<float>(kFadeIn + 1);
                            to[2 * i] = seam[2 * i] + (to[2 * i] - seam[2 * i]) * w;
                            to[2 * i + 1] = seam[2 * i + 1] + (to[2 * i + 1] - seam[2 * i + 1]) * w;
                        }
                    }
                    filled += seg;
                }
                tr->ring->write(reinterpret_cast<const uint8_t*>(chunk.data()), chunkBytes);
                tr->renderPos += kChunkFrames;
            }
            if (aborted) break;
            if (tr->ring->availableToRead() < kMinPrimeBytes) allMin = false;
            if (tr->ring->freeSpace() >= chunkBytes) ringsFull = false;
        }
        // Takes the song references but the renderer cannot open: the UI's only
        // signal that a clip is silent because its file is gone.
        mMissingTakes.store(renderer.missingTakes(), std::memory_order_relaxed);
        if (aborted) {
            ringsFull = false;
            continue;  // the new generation flushes on the next pass
        }

        if (allMin && mSeekGen.load(std::memory_order_acquire) == diskGen &&
            mPrimedGen.load(std::memory_order_relaxed) != diskGen) {
            mPrimedGen.store(diskGen, std::memory_order_release);
        }
        // Keep the 2 ms cadence while there is filling left. Full rings last for
        // well over half a second, so while they only drain a look now and then
        // is enough; a seek or an edit wakes this at once. A truly idle loop
        // parks on the CV above instead.
        if (!ringsFull || waitsForCallback) {
            sleepMs(2);
        } else if (mTransport.load(std::memory_order_relaxed) != kTransportStopped) {
            std::unique_lock<std::mutex> lock(mControlMutex);
            mDiskCv.wait_for(lock, std::chrono::milliseconds(kDrainWaitMs), [&] {
                return mQuit.load(std::memory_order_relaxed) || mDiskWake || !mRetired.empty() ||
                       mSeekGen.load(std::memory_order_relaxed) != diskGen;
            });
        }
    }
}

// ---------------------------------------------------------------- control --

void AudioEngine::retireLocked(TrackArray* array, EffectChain* chain,
                               std::shared_ptr<TrackRT> track, SampleBank* bank,
                               HitList* hits) {
    Retired r;
    r.array = array;
    r.chain = chain;
    r.track = std::move(track);
    r.bank = bank;
    r.hits = hits;
    // Sampled after the caller published the replacement: any burst that can
    // still hold the old pointer started at or before this tick, so it has
    // finished by the time two further bursts have started.
    r.tick = mTicks.load(std::memory_order_acquire);
    mRetired.push_back(std::move(r));
    wakeDiskLocked();
}

void AudioEngine::drainRetiredLocked(bool force) {
    if (mRetired.empty()) return;
    // Streams closed means the output stream has been stopped (or closed
    // under us by Oboe on device loss): no callback is in flight, so nothing
    // has to wait out its ticks.
    const bool dead = force || !mStreamsOpen.load(std::memory_order_acquire);
    const uint64_t now = mTicks.load(std::memory_order_acquire);
    size_t keep = 0;
    for (size_t i = 0; i < mRetired.size(); ++i) {
        Retired& r = mRetired[i];
        const bool heldOn = r.chain && r.chain->held.load(std::memory_order_acquire) && now < r.tick + kHeldTicks;
        if (!dead && (now < r.tick + 2 || heldOn)) {
            if (keep != i) mRetired[keep] = std::move(r);
            ++keep;
            continue;
        }
        delete r.array;
        delete r.chain;
        delete r.bank;
        delete r.hits;
        r.track.reset();  // last reference: ~TrackRT deletes its chain and ring
    }
    mRetired.resize(keep);
}

void AudioEngine::wakeDiskLocked() {
    mDiskWake = true;
    mDiskCv.notify_one();
}

void AudioEngine::wakeRecordLocked() {
    mRecWake = true;
    mRecCv.notify_one();
}

void AudioEngine::rebuildTrackArrayLocked() {
    auto* next = new TrackArray();
    next->tracks.reserve(mRegistry.size());
    for (auto& [id, tr] : mRegistry) {
        next->tracks.push_back(tr.get());
        next->graph.add(id, tr->scratch.data(), tr->routing);
    }
    next->graph.connect();
    TrackArray* old = mTracksRT.exchange(next, std::memory_order_acq_rel);
    // Drop the published meters: with no callback running (streams closed)
    // they would otherwise name tracks that no longer exist.
    mMeterCount.store(0, std::memory_order_release);
    // The disk thread re-snapshots the registry on this bump, and frees the
    // array the callback may still be walking once its ticks have passed.
    mRegistryVersion.fetch_add(1, std::memory_order_relaxed);
    retireLocked(old, nullptr, nullptr);
}

int64_t AudioEngine::requestedPositionLocked() const {
    // A new clip or loop flush can arrive before the callback adopts a seek.
    // In that case the reported playhead still belongs to the previous generation.
    return mCbGenSeen.load(std::memory_order_acquire) == mSeekGen.load(std::memory_order_relaxed)
        ? mPlayhead.load(std::memory_order_relaxed)
        : mPendingSeek.load(std::memory_order_relaxed);
}

void AudioEngine::bumpGenLocked(int64_t position) {
    mPendingSeek.store(position, std::memory_order_relaxed);
    const uint64_t gen = mSeekGen.fetch_add(1, std::memory_order_release) + 1;
    if (!mStreamsOpen.load(std::memory_order_relaxed)) {
        // No callback to adopt the position; do it on its behalf.
        mPlayhead.store(position, std::memory_order_release);
        mCbGenSeen.store(gen, std::memory_order_release);
    }
    wakeDiskLocked();
}

// Creates the track if the current song has not pushed it yet. Every caller has
// passed the generation check first, so the only code that reaches here is the
// controller that owns the open song: an unknown id is a track it is about to
// sync, not a straggler from another song.
AudioEngine::TrackRT* AudioEngine::trackForParamsLocked(int trackId) {
    if (trackId == -1) return &mMaster;
    auto it = mRegistry.find(trackId);
    if (it != mRegistry.end()) return it->second.get();
    auto tr = std::make_shared<TrackRT>(trackId, true);
    TrackRT* raw = tr.get();
    mRegistry.emplace(trackId, std::move(tr));
    rebuildTrackArrayLocked();
    return raw;
}

bool AudioEngine::acceptGenLocked(int64_t gen, const char* what) {
    const int64_t open = mSongGen.load(std::memory_order_relaxed);
    if (open != 0 && gen == open) return true;
    mDroppedCalls.fetch_add(1, std::memory_order_relaxed);
    // One line per generation: a straggler usually arrives in bursts (a whole
    // catalog rescan re-pushing every chain), and the count in the state
    // snapshot carries the rest.
    if (!mDropLogged) {
        mDropLogged = true;
        LOGI("dropped %s from song gen %" PRId64 "; open gen is %" PRId64, what, gen, open);
    }
    return false;
}

// Everything song-scoped, reset in one place: a new song-scoped member gets its
// reset here, not at every call site that opens a song.
void AudioEngine::resetSongScopeLocked() {
    // The registry survives closeStreams (rotation relies on that), so without
    // this, tracks whose ids exist only in the previous song keep their clips,
    // and their open WavReaders keep even deleted takes audible.
    std::vector<std::shared_ptr<TrackRT>> doomed;
    doomed.reserve(mRegistry.size());
    for (auto& [id, tr] : mRegistry) doomed.push_back(tr);
    mRegistry.clear();

    // The master is a track like any other and needs the same wipe.
    mMaster.clips.clear();
    mMaster.gain.store(1.0f, std::memory_order_relaxed);
    mMaster.pan.store(0.0f, std::memory_order_relaxed);
    mMaster.mute.store(false, std::memory_order_relaxed);
    mMaster.solo.store(false, std::memory_order_relaxed);
    mMaster.armed.store(false, std::memory_order_relaxed);
    mMaster.monitor.store(false, std::memory_order_relaxed);
    mMaster.inputMode.store(kInputCh1, std::memory_order_relaxed);
    EffectChain* masterChain = mMaster.chain.exchange(nullptr, std::memory_order_acq_rel);

    rebuildTrackArrayLocked();  // the new array is empty
    if (SampleBank* bank = mSamplesRT.exchange(nullptr, std::memory_order_acq_rel))
        retireLocked(nullptr, nullptr, nullptr, bank);
    if (HitList* hits = mHitsRT.exchange(nullptr, std::memory_order_acq_rel))
        retireLocked(nullptr, nullptr, nullptr, nullptr, hits);
    if (HitList* preview = mPreviewRT.exchange(nullptr, std::memory_order_acq_rel))
        retireLocked(nullptr, nullptr, nullptr, nullptr, preview);
    if (masterChain) retireLocked(nullptr, masterChain, nullptr);
    for (auto& tr : doomed) retireLocked(nullptr, nullptr, std::move(tr));

    // Metronome, loop, transport, playhead.
    mClickEnabled.store(false, std::memory_order_relaxed);
    mFramesPerBeat.store(std::max<int64_t>(1, mSampleRate.load(std::memory_order_relaxed) / 2),
                         std::memory_order_relaxed);  // 120 bpm
    mBeatsPerBar.store(4, std::memory_order_relaxed);
    mCountdown.store(0, std::memory_order_release);
    mLoopEnabled.store(false, std::memory_order_release);
    mLoopStart.store(0, std::memory_order_relaxed);
    mLoopEnd.store(0, std::memory_order_relaxed);
    mTransport.store(kTransportStopped, std::memory_order_release);
    // The disk thread wipes its renderer on the song-generation change; clear
    // the published count here so the poll can't show the old song's takes.
    mMissingTakes.store(0, std::memory_order_relaxed);
    // A take finalized under the previous song must not be collected by this
    // one; the file itself stays on disk and in the take browser.
    mRecResult = RecordResultData{};
    mRecResultReady.store(false, std::memory_order_release);
    mRecError.clear();
    bumpGenLocked(0);  // every song opens at the top
}

void AudioEngine::openSong(int64_t gen) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    // A capture still running is punched out rather than left live across the
    // wipe: the take finalizes on the record thread and stays on disk.
    if (mRecSessionOwned) {
        LOGE("openSong while a take is running; punching out first");
        finishRecordAsyncLocked(false);
    }
    cancelInputCalibrationLocked();
    resetSongScopeLocked();
    mSongGen.store(gen, std::memory_order_release);
    mDropLogged = false;
    LOGI("song gen %" PRId64 " open", gen);
}

void AudioEngine::syncTrackClips(int64_t gen, int trackId, std::vector<ClipRef> clips) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "syncClips")) return;
    TrackRT* tr = trackForParamsLocked(trackId);
    // An identical list must not flush: callers resync clips as a side effect
    // of param edits, and each flush is an audible re-prime stall mid-play.
    // The comparison is by position, because order is meaningful: a later
    // clip plays over an earlier one (Timeline.h), so a reorder is a change.
    const bool changed =
            clips.size() != tr->clips.size() ||
            !std::equal(clips.begin(), clips.end(), tr->clips.begin(),
                        [](const ClipRef& a, const ClipRef& b) {
                            return a.srcStart == b.srcStart && a.length == b.length &&
                                   a.timelineStart == b.timelineStart && a.fadeIn == b.fadeIn &&
                                   a.fadeOut == b.fadeOut && a.gain == b.gain &&
                                   a.path == b.path;
                        });
    if (!changed) return;
    tr->clips = std::move(clips);
    // Flush so already-rendered audio can't play stale. Skipped while
    // recording: capture must not be disturbed, and the controller defers clip
    // syncs until the take is finished.
    if (mTransport.load(std::memory_order_relaxed) != kTransportRecording)
        bumpGenLocked(requestedPositionLocked());
    else
        wakeDiskLocked();  // new material to render even without a flush
}

void AudioEngine::removeTrack(int64_t gen, int trackId) {
    PAW_ASSERT_CONTROL();
    bool sounds = false;
    {
        std::lock_guard<std::mutex> lock(mControlMutex);
        if (!acceptGenLocked(gen, "removeTrack")) return;
        auto it = mRegistry.find(trackId);
        if (it == mRegistry.end()) return;
        sounds = mStreamsOpen.load(std::memory_order_relaxed) &&
                 mTransport.load(std::memory_order_relaxed) != kTransportStopped &&
                 !it->second->mute.exchange(true, std::memory_order_relaxed);
    }
    // While it plays its fader goes down first, which the callback does by itself.
    if (sounds) sleepMs(25);
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "removeTrack")) return;
    auto it = mRegistry.find(trackId);
    if (it == mRegistry.end()) return;
    std::shared_ptr<TrackRT> doomed = it->second;
    mRegistry.erase(it);
    rebuildTrackArrayLocked();  // the new array no longer names it
    // The callback may still be walking the old array, so the track is retired
    // too: its last reference (and the chain its destructor deletes) drops on
    // the disk thread, once the callback has provably moved on.
    retireLocked(nullptr, nullptr, std::move(doomed));
}

void AudioEngine::setTrackParams(int64_t gen, int trackId, float gain, float pan, bool mute,
                                 bool solo, bool armed, int inputMode, bool monitor) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setTrackParams")) return;
    TrackRT* tr = trackForParamsLocked(trackId);
    tr->gain.store(gain, std::memory_order_relaxed);
    tr->pan.store(pan, std::memory_order_relaxed);
    tr->mute.store(mute, std::memory_order_relaxed);
    tr->solo.store(solo, std::memory_order_relaxed);
    tr->armed.store(armed, std::memory_order_relaxed);
    tr->inputMode.store(inputMode, std::memory_order_relaxed);
    tr->monitor.store(monitor, std::memory_order_relaxed);
}

void AudioEngine::setRouting(int64_t gen, int trackId, Routing routing) {
    PAW_ASSERT_CONTROL();
    if (trackId < 0) return;
    routing.prepare();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setRouting")) return;
    TrackRT* tr = trackForParamsLocked(trackId);
    tr->routing = std::make_shared<Routing>(std::move(routing));
    rebuildTrackArrayLocked();
}

void AudioEngine::setTrackVoice(int64_t gen, int trackId, bool voice) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (acceptGenLocked(gen, "setTrackVoice")) trackForParamsLocked(trackId)->voice.store(voice, std::memory_order_relaxed);
}

void AudioEngine::setTrackChain(int64_t gen, int trackId, EffectChain* chain) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setChain")) {
        // Ownership passed to us at the call: a chain built for a song that is
        // not open any more is deleted here rather than installed on whatever
        // track happens to carry that id now.
        delete chain;
        return;
    }
    TrackRT* tr = trackForParamsLocked(trackId);
    if (chain) chain->mayRest(mSampleRate.load(std::memory_order_relaxed));
    EffectChain* old = tr->chain.exchange(chain, std::memory_order_acq_rel);
    // Returns immediately: the old chain waits out the callback on the retire
    // list instead of stalling the UI poll and the ring refill under the lock.
    if (old) retireLocked(nullptr, old, nullptr);
}

// -------------------------------------------------------------- transport --

void AudioEngine::playLocked() {
    if (mInputCalibration.state() != InputCalibrationCapture::Idle) cancelInputCalibrationLocked();
    if (mTransport.load(std::memory_order_relaxed) == kTransportStopped)
        mTransport.store(kTransportPlaying, std::memory_order_release);
    wakeDiskLocked();  // the rings are about to start draining
}

void AudioEngine::stopAllLocked() {
    // A live take ends through the one finalize path there is: capture flips
    // off, the record thread drains and parks the result, the poll collects
    // it. finishRecordAsyncLocked stops the transport itself.
    if (finishRecordAsyncLocked(false)) return;
    // The callback only counts the count-in down while rolling; a leftover
    // value would freeze on screen until the next record.
    mCountdown.store(0, std::memory_order_release);
    mTransport.store(kTransportStopped, std::memory_order_release);
}

int AudioEngine::transportPlayPause() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (mTransport.load(std::memory_order_relaxed) == kTransportStopped) {
        // A stop in the middle of a count-in can leave a rest of it behind.
        mCountdown.store(0, std::memory_order_release);
        playLocked();
    } else {
        stopAllLocked();
    }
    return mTransport.load(std::memory_order_relaxed);
}

bool AudioEngine::transportPlayAfter(int64_t countInFrames) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (mTransport.load(std::memory_order_relaxed) != kTransportStopped) return false;
    mCountdown.store(std::max<int64_t>(0, countInFrames), std::memory_order_release);
    playLocked();
    return mTransport.load(std::memory_order_relaxed) != kTransportStopped;
}

void AudioEngine::transportStopAll() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    stopAllLocked();
}

void AudioEngine::seek(int64_t frame) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    // Only this side can tell whether a take is being captured or finalized
    // right now.
    if (mRecPending.load(std::memory_order_acquire) ||
        mRecCapture.load(std::memory_order_relaxed) ||
        mTransport.load(std::memory_order_relaxed) == kTransportRecording)
        return;
    bumpGenLocked(std::max<int64_t>(0, frame));
}

void AudioEngine::setMetronome(int64_t gen, bool enabled, float bpm, int beatsPerBar) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setMetronome")) return;
    mClickEnabled.store(enabled, std::memory_order_relaxed);
    if (bpm > 0.0f) {
        const int rate = mSampleRate.load(std::memory_order_relaxed);
        mFramesPerBeat.store(std::max<int64_t>(1, std::llround(60.0 * rate / bpm)),
                             std::memory_order_relaxed);
    }
    mBeatsPerBar.store(std::max(1, beatsPerBar), std::memory_order_relaxed);
}

void AudioEngine::setLoop(int64_t gen, bool enabled, int64_t startFrame, int64_t endFrame) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setLoop")) return;
    // Locked while a take is live; the controller re-syncs on collecting it.
    if (mRecSessionOwned) return;
    const bool wasEnabled = mLoopEnabled.load(std::memory_order_relaxed);
    const bool changed = wasEnabled != enabled ||
                         mLoopStart.load(std::memory_order_relaxed) != startFrame ||
                         mLoopEnd.load(std::memory_order_relaxed) != endFrame;
    if (!changed) return;
    // Order matters for lock-free readers: disable, move the bounds, then
    // enable, so no reader ever pairs a new start with an old end.
    mLoopEnabled.store(false, std::memory_order_release);
    mLoopStart.store(std::max<int64_t>(0, startFrame), std::memory_order_relaxed);
    mLoopEnd.store(endFrame, std::memory_order_relaxed);
    mLoopEnabled.store(enabled && endFrame > startFrame, std::memory_order_release);
    // Rings may hold audio rendered under the old mapping; recording defers
    // (capture is linear, the controller re-syncs the loop afterwards).
    if (mTransport.load(std::memory_order_relaxed) != kTransportRecording)
        bumpGenLocked(requestedPositionLocked());
}

// -------------------------------------------------------------- recording --

int AudioEngine::toggleRecordSession(int64_t gen, const std::string& dir,
                                     const std::string& baseName,
                                     int64_t countInFramesIfStopped, int64_t frameLimit) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "toggleRecordSession")) return kRecToggleDropped;
    // Punch-in and punch-out are one decision under one lock: decided from a
    // polled copy of "is it recording", a fast double tap can start a second
    // session or collect a take twice.
    if (mRecSessionOwned || mRecPending.load(std::memory_order_acquire)) {
        finishRecordAsyncLocked(true);  // punch-out; the transport keeps rolling
        return kRecToggleStopped;
    }
    // Count-in only when starting from stop: a punch-in mid-play must not
    // freeze the transport under the musician.
    const int64_t countIn = mTransport.load(std::memory_order_relaxed) == kTransportStopped
                                    ? std::max<int64_t>(0, countInFramesIfStopped)
                                    : 0;
    if (mInputCalibration.state() != InputCalibrationCapture::Idle) cancelInputCalibrationLocked();
    mRecError = startRecordLocked(dir, baseName, countIn, frameLimit);
    return mRecError.empty() ? kRecToggleStarted : kRecToggleError;
}

std::string AudioEngine::lastRecordError() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    return mRecError;
}

// Opens one take per armed track and starts capture. Take files are created
// here, under the same lock that decided to start, so the punch-out branch
// cannot leave an unopened file behind.
std::string AudioEngine::startRecordLocked(const std::string& dir, const std::string& baseName,
                                           int64_t countInFrames, int64_t frameLimit) {
    if (!mStreamsOpen.load(std::memory_order_relaxed) || !mInStream) return "no input device";
    if (mRecSessionOwned) return "already recording";

    const int inCh = mInChannels.load(std::memory_order_relaxed);
    const int rate = mSampleRate.load(std::memory_order_relaxed);
    auto session = std::make_unique<RecordSession>();
    session->bytesPerFrame = mInBytesPerFrame;
    session->bytesPerSample = mInBytesPerSample;
    session->inChannels = inCh;
    for (auto& [id, tr] : mRegistry) {
        if (tr->routing->bus || !tr->armed.load(std::memory_order_relaxed)) continue;
        const int mode = tr->inputMode.load(std::memory_order_relaxed);
        if (mode == kInputNone) continue;
        auto target = std::make_unique<RecordTarget>();
        target->trackId = id;
        target->mode = mode;
        target->path = dir + "/" + baseName + "_t" + std::to_string(id) + ".wav";
        // A stereo take needs a stereo source; the phone mic gives one channel.
        const int channels = (mode == kInputStereo && inCh >= 2) ? 2 : 1;
        if (!target->wav.open(target->path, rate, wavFormatFor(mInFormat), channels)) {
            return "cannot create " + target->path;
        }
        session->targets.push_back(std::move(target));
    }
    if (session->targets.empty()) return "no armed track";
    if (!mPlayedDir.empty()) {
        // An extra: a take never fails for the want of it.
        session->played = std::make_unique<WavWriter>();
        session->playedPath = mPlayedDir + "/" + baseName + ".wav";
        if (!session->played->open(session->playedPath, rate, WavWriter::Format::I16, 2)) session->played.reset();
    }
    mPlayedRing->discardAll();
    mPlayedBroken.store(false, std::memory_order_relaxed);
    mKeepPlayed.store(session->played != nullptr, std::memory_order_relaxed);
    mProbe.cancel();

    // The record thread is idle (no session), so the ring is safely ours.
    mRecRing->discardAll();
    mRecResult = RecordResultData{};  // drop the previous take list
    mRecResultReady.store(false, std::memory_order_release);
    mRecStartFrame.store(-1, std::memory_order_relaxed);
    mRecFrameLimit.store(frameLimit, std::memory_order_relaxed);
    mRecFramesCaptured.store(0, std::memory_order_relaxed);
    mRecSilent.store(0, std::memory_order_relaxed);
    mRecDropped.store(0, std::memory_order_relaxed);
    // With the loop on and its end still ahead, the take records in cycles.
    // Otherwise the loop is off for the take. (That includes a playhead past
    // the end, which never wraps, so the rings hold the right audio.)
    const int64_t from = requestedPositionLocked();
    const int64_t le = mLoopEnd.load(std::memory_order_relaxed);
    if (mLoopEnabled.load(std::memory_order_relaxed) && from < le) {
        session->result.loopStart = mLoopStart.load(std::memory_order_relaxed);
        session->result.loopEnd = le;
    } else {
        mLoopEnabled.store(false, std::memory_order_release);
    }
    for (auto& t : session->targets)
        t->journal.open(t->path, t->wav, t->trackId, session->result.loopStart, session->result.loopEnd, mTakeNote);
    mCountdown.store(std::max<int64_t>(0, countInFrames), std::memory_order_release);
    mRecSessionGen = mSongGen.load(std::memory_order_relaxed);
    mRecSessionOwned = std::move(session);
    mRecSession.store(mRecSessionOwned.get(), std::memory_order_release);
    mRecPending.store(true, std::memory_order_release);
    mRecEndReason.store(kRecEndAsked, std::memory_order_relaxed);
    mRecCapture.store(true, std::memory_order_release);
    mTransport.store(kTransportRecording, std::memory_order_release);
    wakeRecordLocked();
    wakeDiskLocked();
    return "";
}

bool AudioEngine::finishRecordAsync(bool keepRolling) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    return finishRecordAsyncLocked(keepRolling);
}

bool AudioEngine::finishRecordAsyncLocked(bool keepRolling) {
    // No live session: say so rather than re-serving the parked result, which
    // a fast double tap would place on the timeline twice.
    if (!mRecSessionOwned) return false;

    if (mRecCapture.load(std::memory_order_relaxed)) {
        mRecCapture.store(false, std::memory_order_release);
        mRecStopTick.store(mTicks.load(std::memory_order_relaxed), std::memory_order_relaxed);
    }
    mCountdown.store(0, std::memory_order_release);  // a stop during count-in
    mTransport.store(keepRolling ? kTransportPlaying : kTransportStopped,
                     std::memory_order_release);
    wakeDiskLocked();
    return true;
}

bool AudioEngine::finishRecordSync(bool keepRolling) {
    PAW_ASSERT_CONTROL();
    const bool hadSession = finishRecordAsync(keepRolling);
    if (!hadSession && !mRecResultReady.load(std::memory_order_acquire)) return false;

    std::unique_lock<std::mutex> lock(mControlMutex);
    // The record thread's drain condition is always satisfiable here: either
    // the callback advances mTicks past the stop tick, or the streams are gone
    // and mInRaw is null (device loss included). The bound only exists so
    // teardown can't hang.
    for (int i = 0; i < kFinishDrainMs && mRecSessionOwned; ++i) {
        lock.unlock();
        sleepMs(1);
        lock.lock();
    }
    if (mRecSessionOwned) {
        // Should not happen. The session stays with the record thread rather
        // than being finalized from under it; the take is already valid on
        // disk (the writers flush their headers as they go).
        LOGE("record drain timed out; take stays with the record thread");
        return false;
    }
    return true;
}

std::vector<int64_t> AudioEngine::recordResultLongs() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    std::vector<int64_t> out;
    // Consuming the flag is what stops a take landing on the timeline twice:
    // a poll tick racing the teardown collect gets the empty header.
    if (!mRecResultReady.exchange(false, std::memory_order_acq_rel))
        return {-1, 0, 1, 0};
    out.reserve(4 + mRecResult.takes.size() * 2);
    out.push_back(mRecResult.startFrame);
    out.push_back(mRecResult.dropped);
    out.push_back(mRecResult.ioOk ? 1 : 0);
    out.push_back(static_cast<int64_t>(mRecResult.takes.size()));
    for (const RecordedTakeInfo& t : mRecResult.takes) {
        out.push_back(t.trackId);
        out.push_back(t.frames);
    }
    return out;
}

std::vector<std::string> AudioEngine::recordResultPaths() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    std::vector<std::string> out;
    out.reserve(mRecResult.takes.size());
    for (const RecordedTakeInfo& t : mRecResult.takes) out.push_back(t.path);
    return out;
}

std::vector<int64_t> AudioEngine::recordResultLoop() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    return {mRecResult.loopStart, mRecResult.loopEnd};
}

bool AudioEngine::latencyTestStart() {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!mStreamsOpen.load(std::memory_order_relaxed) || !mInStream || mRecSessionOwned ||
        mTransport.load(std::memory_order_relaxed) != kTransportStopped)
        return false;
    if (mInputCalibration.state() != InputCalibrationCapture::Idle) cancelInputCalibrationLocked();
    return mProbe.start(mSampleRate.load(std::memory_order_relaxed),
                        mTicks.load(std::memory_order_acquire));
}

void AudioEngine::demuxAppend(RecordSession& s, const uint8_t* data, size_t bytes) {
    const size_t frames = bytes / static_cast<size_t>(s.bytesPerFrame);
    // With a mono source (phone mic) every mode falls back to channel 0.
    const int inCh = s.inChannels;
    const size_t frameBytes = static_cast<size_t>(s.bytesPerFrame);
    const size_t ch2Off = static_cast<size_t>(std::min(1, inCh - 1)) * s.bytesPerSample;
    for (auto& target : s.targets) {
        // A stereo target keeps the whole input frame; a mono one keeps one
        // sample of it. Either way: size the staging buffer once and copy with
        // a stride, rather than a vector::insert per frame.
        const bool stereo = target->mode != kInputCh1 && target->mode != kInputCh2;
        const size_t sampleBytes = stereo ? frameBytes
                                          : static_cast<size_t>(s.bytesPerSample);
        const size_t srcOff = target->mode == kInputCh2 ? ch2Off : 0;
        target->staging.resize(frames * sampleBytes);
        uint8_t* dst = target->staging.data();
        if (srcOff == 0 && sampleBytes == frameBytes) {
            std::memcpy(dst, data, frames * sampleBytes);
        } else {
            for (size_t f = 0; f < frames; ++f)
                std::memcpy(dst + f * sampleBytes, data + f * frameBytes + srcOff, sampleBytes);
        }
        target->wav.writeSamples(target->staging.data(), target->staging.size());
        target->frames += static_cast<int64_t>(frames);
    }
}

void AudioEngine::finalizeRecordSession(RecordSession& s) {
    // One finalize per session, whoever gets there first: finalizing a writer
    // twice would rewrite a header over a header.
    if (s.finalizing.exchange(true, std::memory_order_acq_rel)) return;
    s.result.startFrame = mRecStartFrame.load(std::memory_order_relaxed);
    s.result.dropped = mRecDropped.load(std::memory_order_relaxed);
    bool ok = true;
    for (auto& target : s.targets) {
        RecordTarget& t = *target;
        if (!t.wav.finalize()) {
            ok = false;
            // The disk filled up or went away. Offer what is really in the
            // file, not what was captured, so the clip ends where the audio
            // does.
            WavReader reader;
            std::string err;
            t.frames = reader.open(t.path, err) ? std::min(t.frames, reader.frames()) : 0;
        }
        // A take that never got a frame (count-in aborted, instant punch-out)
        // is a header-only file; deleting it can't lose audio, and keeping it
        // litters the take browser with 0:00 entries.
        // A take that landed keeps its journal until the song it is in has been saved.
        if (t.frames > 0) {
            if (!s.startNoted) t.journal.start(s.result.startFrame);
            t.journal.done();
        }
        if (t.frames == 0) {
            t.journal.drop();
            if (mRecFramesCaptured.load(std::memory_order_relaxed) > 0) continue;
            std::remove(t.path.c_str());
            continue;
        }
        s.result.takes.push_back({t.trackId, t.frames, t.path});
    }
    if (s.played) {
        // Out of step with the take it is worse than nothing.
        const bool whole = s.played->finalize() && s.result.dropped == 0 &&
                           !mPlayedBroken.load(std::memory_order_relaxed) && !s.result.takes.empty();
        s.played.reset();
        if (!whole) std::remove(s.playedPath.c_str());
    }
    s.result.ioOk = ok;
    s.done.store(true, std::memory_order_release);
}

void AudioEngine::publishRecordResultLocked(RecordSession& s) {
    // A take whose song has been closed under it (openSong punches out) is
    // finalized on disk like any other and shows up in the take browser, but
    // it is never offered to the song that is open now, because its track ids
    // mean something else there.
    const bool sameSong = mRecSessionGen == mSongGen.load(std::memory_order_relaxed);
    if (sameSong) {
        mRecResult = std::move(s.result);
    } else {
        mRecResult = RecordResultData{};
        LOGI("record result from song gen %" PRId64 " not offered; open gen is %" PRId64,
             mRecSessionGen, mSongGen.load(std::memory_order_relaxed));
    }
    mRecSessionOwned.reset();  // destroys s
    mRecPending.store(false, std::memory_order_release);
    mRecResultReady.store(sameSong, std::memory_order_release);
}

void AudioEngine::recordLoop() {
    raiseServicePriority();
    std::vector<uint8_t> buf(1u << 16);
    // ~2 s at the 2 ms loop cadence: frequent enough that a crash loses only
    // the last stdio buffer, rare enough that the seek-back never competes with
    // the drain.
    constexpr int kHeaderFlushIters = 1000;
    int headerFlushIn = kHeaderFlushIters;
    // Empties the ring into the session's writers: both the steady
    // per-iteration drain and the final tail drain before finalize.
    auto drainRing = [&](RecordSession& session) {
        const size_t maxBytes =
                session.bytesPerFrame > 0 ? buf.size() - (buf.size() % session.bytesPerFrame) : buf.size();
        for (;;) {
            const size_t n = mRecRing->read(buf.data(), maxBytes);
            if (n == 0) break;
            demuxAppend(session, buf.data(), n);
        }
    };
    std::vector<int16_t> pcm(buf.size() / sizeof(float));
    auto drainPlayed = [&](RecordSession& session) {
        if (!session.played) return;
        const size_t maxBytes = buf.size() - buf.size() % (2 * sizeof(float));
        while (const size_t n = mPlayedRing->read(buf.data(), maxBytes)) {
            const size_t count = n / sizeof(float);
            for (size_t i = 0; i < count; ++i) {
                float v;
                std::memcpy(&v, buf.data() + i * sizeof(float), sizeof v);
                pcm[i] = static_cast<int16_t>(std::lround(std::clamp(v, -1.0f, 1.0f) * 32767.0f));
            }
            session.played->writeSamples(reinterpret_cast<const uint8_t*>(pcm.data()), count * sizeof(int16_t));
        }
    };
    while (!mQuit.load(std::memory_order_acquire)) {
        RecordSession* s = mRecSession.load(std::memory_order_acquire);
        if (!s || s->done.load(std::memory_order_acquire)) {
            // Nothing to drain: park until a take starts (or shutdown says
            // otherwise). Both set mRecWake under the mutex this waits on.
            std::unique_lock<std::mutex> lock(mControlMutex);
            mRecCv.wait_for(lock, std::chrono::milliseconds(kIdleWaitMs), [&] {
                if (mQuit.load(std::memory_order_relaxed) || mRecWake) return true;
                RecordSession* cur = mRecSession.load(std::memory_order_acquire);
                return cur != nullptr && !cur->done.load(std::memory_order_acquire);
            });
            mRecWake = false;
            continue;
        }
        drainRing(*s);
        drainPlayed(*s);
        if (!s->startNoted && mRecStartFrame.load(std::memory_order_acquire) >= 0) {
            s->startNoted = true;
            for (auto& t : s->targets) t->journal.start(mRecStartFrame.load(std::memory_order_relaxed));
        }
        if (mRecCapture.load(std::memory_order_acquire) && --headerFlushIn <= 0) {
            headerFlushIn = kHeaderFlushIters;
            // Keeps every in-flight take valid on disk: if the process dies
            // (a third-party plugin can take it down), the header already
            // describes the audio written so far instead of claiming zero.
            for (auto& t : s->targets) {
                t->wav.flushHeader();
                t->journal.frames(t->wav.framesWritten());
            }
        }
        if (!mRecCapture.load(std::memory_order_acquire)) {
            // Wait until the callback has certainly passed the stop point,
            // then drain the tail and finalize so no captured audio is lost.
            const uint64_t stopTick = mRecStopTick.load(std::memory_order_relaxed);
            const bool callbackDone =
                    !mInRaw.load(std::memory_order_acquire) ||
                    mTicks.load(std::memory_order_acquire) >= stopTick + 2;
            if (callbackDone) {
                drainRing(*s);
                drainPlayed(*s);
                finalizeRecordSession(*s);
                // Nobody else reads mRecSession, and publishing destroys the
                // session, so drop the pointer first.
                mRecSession.store(nullptr, std::memory_order_release);
                std::lock_guard<std::mutex> lock(mControlMutex);
                if (mRecSessionOwned.get() == s) publishRecordResultLocked(*s);
                continue;  // s is gone
            }
        }
        sleepMs(2);
    }
}

// ---------------------------------------------------------------- sampler --

void AudioEngine::setSamples(int64_t gen, std::unique_ptr<SampleBank> bank) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setSamples")) return;  // bank freed on the way out
    SampleBank* old = mSamplesRT.exchange(bank.release(), std::memory_order_acq_rel);
    if (old) retireLocked(nullptr, nullptr, nullptr, old);
}

void AudioEngine::setHits(int64_t gen, std::unique_ptr<HitList> hits) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setHits")) return;
    if (HitList* old = mHitsRT.exchange(hits.release(), std::memory_order_acq_rel))
        retireLocked(nullptr, nullptr, nullptr, nullptr, old);
}

void AudioEngine::setPreview(int64_t gen, std::unique_ptr<HitList> preview) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setPreview")) return;
    if (HitList* old = mPreviewRT.exchange(preview.release(), std::memory_order_acq_rel))
        retireLocked(nullptr, nullptr, nullptr, nullptr, old);
}

void AudioEngine::triggerSample(int index, float velocity) {
    PAW_ASSERT_CONTROL();
    const SampleTrigger trig{index, velocity};
    mTriggers.write(reinterpret_cast<const uint8_t*>(&trig), sizeof trig);
}

void AudioEngine::deck(int what, int index, float a, float b) {
    PAW_ASSERT_CONTROL();
    // A paused callback can accumulate motion. Leave room for release and Off.
    if (what == ScratchDeck::Turn && mDeckEvents.freeSpace() <= 8 * sizeof(ScratchDeck::Event)) return;
    const ScratchDeck::Event e{what, index, a, b};
    mDeckEvents.write(reinterpret_cast<const uint8_t*>(&e), sizeof e);
}

void AudioEngine::setChainControl(int64_t gen, int trackId, int unitIdx, int controlIdx,
                                  float value) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setEffectParam")) return;
    TrackRT* tr = trackForParamsLocked(trackId);
    EffectChain* chain = tr->chain.load(std::memory_order_acquire);
    if (chain) chain->setControl(static_cast<size_t>(unitIdx), static_cast<size_t>(controlIdx),
                                 value);
}

void AudioEngine::setTakeNote(const std::string& note) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    mTakeNote = note;
}

void AudioEngine::setPlayedDir(const std::string& dir) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    mPlayedDir = dir;
}

float AudioEngine::chainReadout(int trackId, int unitIdx, int which) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    const TrackArray* arr = mTracksRT.load(std::memory_order_acquire);
    if (arr && unitIdx >= 0)
        for (const TrackRT* tr : arr->tracks)
            if (tr->id == trackId)
                if (const EffectChain* chain = tr->chain.load(std::memory_order_acquire))
                    return chain->readout(static_cast<size_t>(unitIdx), which);
    return 0.0f;
}

bool AudioEngine::chainScope(int trackId, int unitIdx, float* out, unsigned n) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    const TrackArray* arr = mTracksRT.load(std::memory_order_acquire);
    if (arr && unitIdx >= 0)
        for (const TrackRT* tr : arr->tracks)
            if (tr->id == trackId)
                if (const EffectChain* chain = tr->chain.load(std::memory_order_acquire))
                    return chain->scope(static_cast<size_t>(unitIdx), out, n);
    return false;
}

void AudioEngine::setChainUnitState(int64_t gen, int trackId, int unitIdx, bool bypass,
                                    float mix) {
    PAW_ASSERT_CONTROL();
    std::lock_guard<std::mutex> lock(mControlMutex);
    if (!acceptGenLocked(gen, "setEffectUnitState")) return;
    TrackRT* tr = trackForParamsLocked(trackId);
    EffectChain* chain = tr->chain.load(std::memory_order_acquire);
    if (chain) chain->setUnitState(static_cast<size_t>(unitIdx), bypass, mix);
}

// ------------------------------------------------------------------ state --

// Both polls are lock-free by construction: every field they read is an atomic
// written by the callback or by the control thread at open/close. They run on
// the UI poll thread and must never be reached from the callback, as the debug
// assert enforces.
void AudioEngine::stateSnapshot(int64_t* out) {
    PAW_ASSERT_CONTROL();
    const bool open = mStreamsOpen.load(std::memory_order_acquire);
    const bool inOpen = open && mInputOpen.load(std::memory_order_acquire);
    out[kStTransport] = mTransport.load(std::memory_order_relaxed);
    out[kStPlayhead] = mPlayhead.load(std::memory_order_relaxed);
    out[kStCountdown] = mCountdown.load(std::memory_order_relaxed);
    out[kStRecStartFrame] = mRecStartFrame.load(std::memory_order_relaxed);
    out[kStRecSilent] = mRecSilent.load(std::memory_order_relaxed);
    out[kStRecFrames] = mRecFramesCaptured.load(std::memory_order_relaxed);
    out[kStRecording] = mRecCapture.load(std::memory_order_relaxed) ? 1 : 0;
    out[kStRecPending] = mRecPending.load(std::memory_order_acquire) ? 1 : 0;
    out[kStRecResultReady] = mRecResultReady.load(std::memory_order_acquire) ? 1 : 0;
    out[kStOutputOpen] = open ? 1 : 0;
    out[kStInputOpen] = inOpen ? 1 : 0;
    out[kStDeviceLost] = mDeviceLost.load(std::memory_order_relaxed) ? 1 : 0;
    out[kStInChannels] = inOpen ? mInChannels.load(std::memory_order_relaxed) : 0;
    out[kStInDeviceId] = inOpen ? mInDeviceId.load(std::memory_order_relaxed) : 0;
    out[kStSampleRate] = mSampleRate.load(std::memory_order_relaxed);
    out[kStDroppedCalls] = mDroppedCalls.load(std::memory_order_relaxed);
    out[kStMissingTakes] = mMissingTakes.load(std::memory_order_relaxed);
    out[kStPreviewPos] = mPreviewPosPub.load(std::memory_order_relaxed);
    out[kStXRuns] = open ? mOutXRunsPub.load(std::memory_order_relaxed) + mInXRunsPub.load(std::memory_order_relaxed) + mRingsDry.load(std::memory_order_relaxed) : 0;
    out[kStInputXRunsAvailable] = inOpen && mInXRunsAvailable.load(std::memory_order_relaxed) ? 1 : 0;
    out[kStOutputBuffer] = open ? mOutBufferPub.load(std::memory_order_relaxed) : 0;
    out[kStMonitorUnderruns] = inOpen ? mMonUnderrunsPub.load(std::memory_order_relaxed) : 0;
    out[kStMonitorSkips] = inOpen ? mMonSkipsPub.load(std::memory_order_relaxed) : 0;
    out[kStMonitorCushion] = inOpen ? mMonCushionPub.load(std::memory_order_relaxed) : 0;
    out[kStMonitorFill] = inOpen ? mMonFillPub.load(std::memory_order_relaxed) : 0;
    out[kStOutputExtra] = open ? mOutExtraPub.load(std::memory_order_relaxed) : 0;
    out[kStRecEndReason] = mRecEndReason.load(std::memory_order_relaxed);
}

int AudioEngine::meterSnapshot(int* ids, float* peaks, int cap) {
    PAW_ASSERT_CONTROL();
    int n = mMeterCount.load(std::memory_order_acquire);
    if (n > kMaxMeters) n = kMaxMeters;
    if (n > cap) n = cap;
    for (int i = 0; i < n; ++i) {
        ids[i] = mMeterSlots[i].id.load(std::memory_order_relaxed);
        peaks[i] = mMeterSlots[i].peak.load(std::memory_order_relaxed);
    }
    // The master rides along as id -1 so one call serves the whole poll.
    if (n < cap) {
        ids[n] = -1;
        peaks[n] = mMasterPeak.load(std::memory_order_relaxed);
        ++n;
    }
    return n;
}
