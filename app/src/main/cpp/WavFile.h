#pragma once

#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

struct WavData {
    int sampleRate = 0;
    int channels = 0;
    std::vector<float> interleaved;  // [-1, 1]
};

// Reads a 16-bit PCM WAV (the bundled test signal). Returns false on any
// parse problem; err gets a short reason.
bool loadWav16(const std::string& path, WavData& out, std::string& err);

// Converts one sample from any format AAudio delivers to float in [-1, 1).
inline float pcmSampleToFloat(const uint8_t* p, int bytesPerSample, bool isFloat) {
    if (isFloat) {
        float v;
        __builtin_memcpy(&v, p, 4);
        return v;
    }
    switch (bytesPerSample) {
        case 2: {
            int16_t v;
            __builtin_memcpy(&v, p, 2);
            return v / 32768.0f;
        }
        case 3: {  // packed little-endian, sign in the top byte
            const uint32_t u = static_cast<uint32_t>(p[0]) << 8 |
                               static_cast<uint32_t>(p[1]) << 16 |
                               static_cast<uint32_t>(p[2]) << 24;
            return static_cast<float>(static_cast<int32_t>(u) >> 8) / 8388608.0f;
        }
        default: {
            int32_t v;
            __builtin_memcpy(&v, p, 4);
            return v / 2147483648.0f;
        }
    }
}

// Streams sample data to disk in one of the formats AAudio can deliver,
// so takes land bit-identical to the hardware stream.
class WavWriter {
public:
    enum class Format { I16, I24Packed, I32, Float32 };

    bool open(const std::string& path, int sampleRate, Format fmt, int channels = 1);
    void writeSamples(const uint8_t* data, size_t bytes);  // raw interleaved sample bytes
    // Patches the RIFF sizes in place and flushes, leaving the file valid as
    // written so far, then returns the write position to the end. Called
    // periodically during capture so a crashed process leaves a readable WAV
    // instead of one whose header claims zero frames.
    bool flushHeader();
    bool finalize();  // patches RIFF sizes; returns false on any I/O error so far
    // Whole frames that reached the file so far. After a failed write this can
    // still count bytes the C library buffered and then lost, so a take that
    // finalized with an error is measured with a WavReader instead.
    int64_t framesWritten() const { return static_cast<int64_t>(mDataBytes) / mBytesPerFrame; }
    // What a TakeJournal needs to find the audio again without the header.
    int64_t dataOffset() const { return mDataSizePos + 4; }
    int sampleRate() const { return mSampleRate; }
    int channels() const { return mChannels; }
    int bits() const { return mBytesPerFrame / mChannels * 8; }
    bool isFloat() const { return mFloat; }
    ~WavWriter();

private:
    bool patchSizes(long end);

    FILE* mFile = nullptr;
    long mDataSizePos = 0;
    long mRiffSizePos = 0;
    size_t mDataBytes = 0;
    int mBytesPerFrame = 1;
    int mSampleRate = 0;
    int mChannels = 1;
    bool mFloat = false;
    bool mIoError = false;
};

// Lies beside a take of ours for as long as it isn't safely in a song:
// <take>.rec, a few lines of text saying what the bytes are and where in the
// song they belong. Lines are only ever added, so a process that dies while
// writing one leaves the ones before it whole.
class TakeJournal {
public:
    // Reads the format off [wav], which is open. No journal is no reason to
    // stop a take: every call does nothing then.
    void open(const std::string& takePath, const WavWriter& wav, int trackId,
              int64_t loopStart, int64_t loopEnd, const std::string& note);
    void start(int64_t songFrame);  // once, as soon as the first frame is in
    void frames(int64_t count);     // that many are on the disk
    void done();                    // the take is finished and its header right
    void close();
    // For a take that came to nothing.
    void drop();
    ~TakeJournal() { close(); }

private:
    void line(const char* key, int64_t value);
    FILE* mFile = nullptr;
    std::string mPath;
};

struct RecoveredTake {
    int64_t frames = 0;  // 0: there is nothing to recover, and no file
    int64_t start = -1;  // the playhead at the first frame, -1 when it never came to that
    int64_t loopStart = -1, loopEnd = -1;
    int trackId = 0;
    bool complete = false;  // the take itself is whole: path is the take, nothing was copied
    std::string note, path;
};

// Reads a journal and makes a whole WAV at [out] of every complete frame its
// take has on the disk, header or no header. The take is only read. Never for
// a file without a journal: what follows the audio in somebody else's WAV may
// be anything.
RecoveredTake recoverTake(const std::string& journalPath, const std::string& out);

// Seekable streaming reader for the take files the engine plays back:
// PCM 16/24-packed/32-bit int and 32-bit float, any channel count.
// Immutable takes mean one reader per consumer needs no locking.
class WavReader {
public:
    bool open(const std::string& path, std::string& err);
    void close();
    ~WavReader() { close(); }

    int sampleRate() const { return mSampleRate; }
    int channels() const { return mChannels; }
    int64_t frames() const { return mFrames; }

    // Reads up to numFrames starting at frameOffset, converted to float and
    // mapped to dstChannels (mono sources duplicate; averaging when folding
    // down to mono). Returns frames actually read; dst gets frames*dstChannels
    // floats. Frames past EOF are not written; the caller zero-fills.
    int64_t readFrames(int64_t frameOffset, int64_t numFrames, float* dst, int dstChannels);

private:
    FILE* mFile = nullptr;
    int mSampleRate = 0;
    int mChannels = 0;
    int mBytesPerSample = 0;
    bool mFloat = false;
    int64_t mFrames = 0;
    long mDataOffset = 0;
    std::vector<uint8_t> mBuf;
};
