# Signalsmith Stretch and Linear

Pitch shift and time stretch for clip edits. Unmodified headers, MIT licensed:

- `signalsmith-stretch.h` from https://github.com/Signalsmith-Audio/signalsmith-stretch at 88061fd4eda56a2353c5d65c74aa3f4ccf76f9da
- `signalsmith-linear/stft.h` and `fft.h` from https://github.com/Signalsmith-Audio/linear at 7bb1c8f36794d6980080ce817c91f8da8fe56a66

The optional platform back ends those headers can include are not vendored; the portable code is what gets built. Used only by `ClipFx.cpp`, which runs off the audio thread and writes a new file.
