#include "Sampler.h"

#include <algorithm>

#include "Mix.h"
#include "Varispeed.h"
#include "WavFile.h"

namespace {
// A sound cut out of the middle of another begins and ends in full swing.
constexpr int kSoftStart = 48, kSoftEnd = 240;
}  // namespace

bool loadSampleSlice(const std::string& path, int64_t srcStart, int64_t length, Sample& out,
                     std::string& err) {
    WavReader reader;
    if (!reader.open(path, err)) return false;
    const int64_t start = std::max<int64_t>(0, srcStart);
    const int64_t frames = std::min(length, reader.frames() - start);
    if (frames <= 0) {
        err = "empty slice";
        return false;
    }
    std::vector<float> stereo(static_cast<size_t>(frames) * 2, 0.0f);
    const int64_t got = reader.readFrames(start, frames, stereo.data(), 2);
    if (got <= 0) {
        err = "read failed";
        return false;
    }
    stereo.resize(static_cast<size_t>(got) * 2);
    out.own(std::move(stereo));
    return true;
}

VoicePool::VoicePool() { Varispeed::get(); }

void VoicePool::adopt(const SampleBank* bank) {
    if (bank == mBank) return;
    // The old bank may be gone already: nothing of it is looked at.
    const int n = bank ? static_cast<int>(bank->samples.size()) : 0;
    auto same = [&](int i, const Voice& v) { return bank->samples[i].id == v.sound && bank->samples[i].trackId == v.track; };
    for (Voice& v : mVoices) {
        if (v.sample < 0) continue;
        if (v.sample < n && same(v.sample, v)) continue;
        int found = -1;
        for (int i = 0; i < n && found < 0; ++i)
            if (same(i, v)) found = i;
        v.sample = found;
    }
    mBank = bank;
}

int VoicePool::sounding() const {
    int n = 0;
    for (const Voice& v : mVoices)
        if (v.sample >= 0 && v.fadeLeft < 0) ++n;
    return n;
}

void VoicePool::startHits(const HitList& list, int64_t from, int frames, int burstOffset) {
    const auto& h = list.hits;
    auto it = std::lower_bound(h.begin(), h.end(), from,
                               [](const SampleHit& a, int64_t f) { return a.frame < f; });
    for (; it != h.end() && it->frame < from + frames; ++it)
        start(it->sample, it->velocity, static_cast<int>(it->frame - from) + burstOffset, false, it->length);
}

void VoicePool::stop(Voice& v, int64_t in, int over) {
    if (v.fadeLeft >= 0 || v.stopIn <= in) return;  // ending already
    if (in <= v.delay && v.age == 0) {  // before it was heard at all
        v.sample = -1;
        return;
    }
    v.stopIn = in;
    v.stopOver = over;
}

void VoicePool::release(int index) {
    if (!mBank || index < 0 || index >= static_cast<int>(mBank->samples.size())) return;
    const SampleShape& s = mBank->samples[index].shape;
    if (!s.hold) return;
    for (Voice& v : mVoices)
        // A tap shorter than a burst is still a tap: it is heard for a moment.
        if (v.sample == index && v.live) stop(v, v.age > 0 ? 0 : v.delay + kCutFrames, letGo(s));
}

void VoicePool::start(int index, float velocity, int delay, bool live, int64_t length) {
    if (!mBank || index < 0 || index >= static_cast<int>(mBank->samples.size())) return;
    const Sample& s = mBank->samples[index];
    if (!s.audio) return;
    delay = std::max(0, delay);

    if (s.shape.cutsItself || s.shape.group != 0)
        for (Voice& v : mVoices) {
            if (v.sample < 0) continue;
            const Sample& o = mBank->samples[v.sample];
            if ((v.sample == index && s.shape.cutsItself) ||
                (s.shape.group != 0 && o.shape.group == s.shape.group && o.trackId == s.trackId))
                stop(v, delay, kCutFrames);
        }

    // Too many sounding: fade the oldest one out under the new one.
    if (sounding() >= kMaxSounding) {
        Voice* oldest = nullptr;
        for (Voice& v : mVoices)
            if (v.sample >= 0 && v.fadeLeft < 0 && (!oldest || v.order < oldest->order))
                oldest = &v;
        if (oldest) {
            oldest->fadeLeft = oldest->stopOver = kStealFrames;
            oldest->stopIn = kNever;
        }
    }

    // A free slot, else the oldest slot of all, cut hard. That only happens
    // when every spare slot is still fading, which takes kSlots - kMaxSounding
    // triggers inside 2 ms.
    Voice* slot = nullptr;
    for (Voice& v : mVoices) {
        if (v.sample < 0) {
            slot = &v;
            break;
        }
        if (!slot || v.order < slot->order) slot = &v;
    }
    *slot = Voice{};
    slot->sample = index;
    slot->sound = s.id;
    slot->track = s.trackId;
    slot->delay = delay;
    slot->gain = std::clamp(velocity, 0.0f, 1.0f);
    slot->l = -1.0f;
    if (s.shape.hold && length > 0) {
        slot->stopIn = delay + length;
        slot->stopOver = letGo(s.shape);
    }
    slot->order = mNextOrder++;
    slot->live = live;
}

void VoicePool::renderVoice(Voice& v, int frames, float* dst) {
    if (v.stopIn != kNever) v.stopIn = std::max<int64_t>(v.stopIn, v.delay);
    if (v.delay >= frames) {
        v.delay -= frames;
        if (v.stopIn != kNever) v.stopIn -= frames;
        return;
    }
    if (v.delay > 0) {
        frames -= v.delay;
        if (dst) dst += 2 * v.delay;
        if (v.stopIn != kNever) v.stopIn -= v.delay;
        v.delay = 0;
    }
    const Sample& s = mBank->samples[v.sample];
    const SampleShape& how = s.shape;
    const float* const sound = s.audio->data();
    const int64_t from = s.from(), to = s.to();
    const auto span = static_cast<double>(to - from);
    const int fadeIn = std::max(how.fadeIn, from > 0 || how.reverse ? kSoftStart : 0);
    const int fadeOut = std::max(how.fadeOut, to < s.frames || how.reverse ? kSoftEnd : 0);
    const bool plain = how.rate == 1.0 && v.pos == std::floor(v.pos);
    const Varispeed& vari = Varispeed::get();

    // A knob that moves is followed over the burst.
    const PanGains level = panGains(v.gain * how.gain, how.pan);
    if (v.l < 0.0f) { v.l = level.l; v.r = level.r; }
    const float dl = (level.l - v.l) / static_cast<float>(frames), dr = (level.r - v.r) / static_cast<float>(frames);

    for (int i = 0; i < frames; ++i) {
        if (v.pos >= span) { v.sample = -1; return; }
        if (v.stopIn == 0) { v.fadeLeft = v.stopOver; v.stopIn = kNever; }
        if (v.fadeLeft == 0) { v.sample = -1; return; }
        if (dst) {
            float l, r;
            if (plain) {
                const int64_t at = how.reverse ? to - 1 - static_cast<int64_t>(v.pos) : from + static_cast<int64_t>(v.pos);
                l = sound[2 * at];
                r = sound[2 * at + 1];
            } else {
                vari.read(sound, s.frames, how.reverse ? static_cast<double>(to - 1) - v.pos : static_cast<double>(from) + v.pos, how.rate, l, r);
            }
            float g = 1.0f;
            if (v.age < fadeIn) g = static_cast<float>(v.age) / static_cast<float>(fadeIn);
            if (fadeOut > 0) {
                const double left = (span - v.pos) / how.rate;
                if (left < fadeOut) { const auto x = static_cast<float>(left / fadeOut); g *= x * x; }
            }
            if (v.fadeLeft >= 0) g *= static_cast<float>(v.fadeLeft) / static_cast<float>(v.stopOver);
            dst[2 * i] += l * g * v.l;
            dst[2 * i + 1] += r * g * v.r;
        }
        v.l += dl;
        v.r += dr;
        v.pos += how.rate;
        ++v.age;
        if (v.fadeLeft > 0) --v.fadeLeft;
        if (v.stopIn != kNever) --v.stopIn;
    }
    v.l = level.l;
    v.r = level.r;
    if (v.pos >= span || v.fadeLeft == 0) v.sample = -1;
}
