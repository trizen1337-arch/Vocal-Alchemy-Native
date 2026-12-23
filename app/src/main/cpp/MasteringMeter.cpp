#include "MasteringMeter.h"
#include <algorithm>
#include <iomanip>
#include <locale>
#include <mutex>
#include <sstream>

namespace {
// libebur128 v1.2.6 rebuilds global lookup tables on init. Serialize wrapper
// calls to avoid data races even if a future caller scans in parallel.
std::mutex meterMutex;
double db(double p) { return p > 0 ? 20.0 * std::log10(p) : -std::numeric_limits<double>::infinity(); }
void jsonNumber(std::ostringstream& o, double v) {
    if (std::isfinite(v)) o << v; else o << "null";
}
}
std::string MasteringMeasurement::toJson() const {
    if (!error.empty()) return error; // errors use the existing mixdown string contract
    std::ostringstream o;
    o.imbue(std::locale::classic());
    o << std::setprecision(10) << "{\"lufs\":";
    jsonNumber(o, integratedLufs);
    o << ",\"samplePeakDbfs\":"; jsonNumber(o, samplePeakDbfs);
    o << ",\"truePeakDbtp\":"; jsonNumber(o, truePeakDbtp);
    o << ",\"frames\":" << frames << ",\"clippedSamples\":" << clippedSamples << "}";
    return o.str();
}
MasteringMeter::MasteringMeter(int rate) {
    // PAW projects are 48 kHz; support common import rates for host fixtures.
    if (rate < 8000 || rate > 192000) { result_.error = "unsupported measurement sample rate"; return; }
    std::lock_guard<std::mutex> lock(meterMutex);
    state_ = ebur128_init(2, static_cast<unsigned long>(rate),
        EBUR128_MODE_I | EBUR128_MODE_TRUE_PEAK | EBUR128_MODE_HISTOGRAM);
    if (!state_) result_.error = "could not initialize loudness meter";
}
MasteringMeter::~MasteringMeter() {
    std::lock_guard<std::mutex> lock(meterMutex);
    if (state_) ebur128_destroy(&state_);
}
bool MasteringMeter::add(const float* stereo, size_t frames) {
    if (finished_ || !state_ || !result_.error.empty()) return false;
    if (frames == 0) return true;
    if (!stereo) { result_.error = "invalid measurement buffer"; return false; }
    for (size_t i=0; i<frames*2; ++i) {
        if (!std::isfinite(stereo[i])) {
            result_.error = "non-finite audio in mix; inspect track effects";
            return false;
        }
        if (std::fabs(stereo[i]) > 1.0f) ++result_.clippedSamples;
    }
    std::lock_guard<std::mutex> lock(meterMutex);
    if (ebur128_add_frames_float(state_, stereo, frames) != EBUR128_SUCCESS) {
        result_.error = "loudness measurement failed"; return false;
    }
    result_.frames += frames;
    return true;
}
MasteringMeasurement MasteringMeter::finish() {
    if (finished_) return result_;
    finished_ = true;
    if (!state_ || !result_.error.empty()) return result_;
    if (!result_.frames) { result_.error = "nothing to measure"; return result_; }
    std::lock_guard<std::mutex> lock(meterMutex);
    double sample[2] = {}, peak[2] = {};
    if (ebur128_loudness_global(state_, &result_.integratedLufs) != EBUR128_SUCCESS ||
        ebur128_sample_peak(state_, 0, &sample[0]) != EBUR128_SUCCESS ||
        ebur128_sample_peak(state_, 1, &sample[1]) != EBUR128_SUCCESS) {
        result_.error = "could not read loudness measurement"; return result_;
    }
    const float tail[128] = {};
    if (ebur128_add_frames_float(state_, tail, 64) != EBUR128_SUCCESS ||
        ebur128_true_peak(state_, 0, &peak[0]) != EBUR128_SUCCESS ||
        ebur128_true_peak(state_, 1, &peak[1]) != EBUR128_SUCCESS) {
        result_.error = "could not read true peak"; return result_;
    }
    result_.samplePeakDbfs = db(std::max(sample[0], sample[1]));
    result_.truePeakDbtp = db(std::max(peak[0], peak[1]));
    return result_;
}
