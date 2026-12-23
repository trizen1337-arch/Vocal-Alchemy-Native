#include "LatencyProbe.h"

#include <algorithm>
#include <cmath>

std::vector<float> LatencyProbe::makeChirp(int sampleRate) {
    // 30 ms sweep, 800 Hz to 5 kHz: inside what phone speakers and mics carry,
    // and a sweep has one sharp correlation peak where a beep has many.
    const int n = sampleRate * 3 / 100;
    std::vector<float> c(static_cast<size_t>(n));
    const double T = static_cast<double>(n) / sampleRate;
    for (int i = 0; i < n; ++i) {
        const double t = static_cast<double>(i) / sampleRate;
        const double phase = 2.0 * M_PI * (800.0 * t + (5000.0 - 800.0) * t * t / (2.0 * T));
        const double window = 0.5 - 0.5 * std::cos(2.0 * M_PI * i / (n - 1));
        c[static_cast<size_t>(i)] = static_cast<float>(0.7 * window * std::sin(phase));
    }
    return c;
}

bool LatencyProbe::start(int sampleRate, uint64_t tick) {
    if (state() == kRunning) return false;
    // After a cancel the callback may still be inside the burst that was
    // using the buffers.
    if (mCancelTick != 0 && tick < mCancelTick + 3) return false;
    mChirp = makeChirp(sampleRate);
    mFirstAt = sampleRate / 2;
    mSpacing = sampleRate * 7 / 10;
    mMaxDelay = sampleRate * 6 / 10;
    mRec.assign(static_cast<size_t>(mFirstAt + mSpacing * kChirps + sampleRate / 10), 0.0f);
    mOutPos = mInPos = 0;
    mCancelTick = 0;
    mState.store(kRunning, std::memory_order_release);
    return true;
}

void LatencyProbe::process(float* out, int frames, const float* in, int inFrames) {
    if (mState.load(std::memory_order_acquire) != kRunning) return;
    const int len = static_cast<int>(mChirp.size());
    for (int i = 0; i < frames; ++i) {
        const int p = mOutPos + i - mFirstAt;
        if (p < 0) continue;
        const int k = p / mSpacing, at = p % mSpacing;
        if (k >= kChirps || at >= len) continue;
        out[2 * i] += mChirp[static_cast<size_t>(at)];
        out[2 * i + 1] += mChirp[static_cast<size_t>(at)];
    }
    mOutPos += frames;
    const int room = static_cast<int>(mRec.size()) - mInPos;
    const int n = std::min(inFrames, room);
    for (int i = 0; i < n; ++i)
        mRec[static_cast<size_t>(mInPos + i)] = 0.5f * (in[2 * i] + in[2 * i + 1]);
    mInPos += n;
    if (mOutPos >= static_cast<int>(mRec.size())) {
        int e = kRunning;
        mState.compare_exchange_strong(e, kDone, std::memory_order_acq_rel);
    }
}

int LatencyProbe::analyze() {
    if (state() != kDone) return -1;
    const int result = measure(mRec, mChirp, mFirstAt, mSpacing, mMaxDelay);
    int e = kDone;
    mState.compare_exchange_strong(e, kIdle);
    return result;
}

int LatencyProbe::measure(const std::vector<float>& rec, const std::vector<float>& chirp,
                          int firstAt, int spacing, int maxDelay) {
    const int len = static_cast<int>(chirp.size());
    double chirpEnergy = 0.0;
    for (float v : chirp) chirpEnergy += static_cast<double>(v) * v;
    std::vector<int> found;
    std::vector<float> score(static_cast<size_t>(maxDelay));
    for (int k = 0; k < kChirps; ++k) {
        const int base = firstAt + k * spacing;
        if (base + maxDelay + len > static_cast<int>(rec.size())) break;
        double energy = 0.0;
        for (int i = 0; i < len; ++i) {
            const double v = rec[static_cast<size_t>(base + i)];
            energy += v * v;
        }
        float best = 0.0f;
        for (int d = 0; d < maxDelay; ++d) {
            const float* x = rec.data() + base + d;
            float dot = 0.0f;
            for (int i = 0; i < len; ++i) dot += x[i] * chirp[static_cast<size_t>(i)];
            // Magnitude: a speaker or a mic may flip polarity.
            const double norm = std::sqrt(std::max(energy, 1e-9) * chirpEnergy);
            const float s = static_cast<float>(std::fabs(dot) / norm);
            score[static_cast<size_t>(d)] = s;
            best = std::max(best, s);
            const double out = x[0], in = x[len];
            energy += in * in - out * out;
        }
        if (best < 0.35f) continue;  // nothing that looks like the chirp
        // The first strong arrival is the direct sound; a later, louder one
        // is the room.
        int at = 0;
        while (score[static_cast<size_t>(at)] < 0.75f * best) ++at;
        // The correlation ripples at the chirp's own pitch, so the crossing can
        // be a side peak: the arrival is the highest point in the next 2 ms.
        const auto from = score.begin() + at;
        const auto to = score.begin() + std::min(maxDelay, at + 96);
        at = static_cast<int>(std::max_element(from, to) - score.begin());
        found.push_back(at);
    }
    if (found.size() < 4) return -1;
    std::sort(found.begin(), found.end());
    const int median = found[found.size() / 2];
    const int agree = static_cast<int>(std::count_if(found.begin(), found.end(), [&](int d) {
        return std::abs(d - median) <= 96;  // 2 ms at 48 kHz
    }));
    return agree >= 4 ? median : -1;
}
