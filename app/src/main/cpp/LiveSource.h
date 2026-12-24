#pragma once

// Something that makes sound as it is played, to be mixed into one track ahead
// of its effects. Both calls come from the audio callback: no locks, no
// allocation, no waiting.
class LiveSource {
public:
    virtual ~LiveSource() = default;
    virtual bool active() const = 0;
    virtual void mixInto(float* stereo, int frames) = 0;
};
