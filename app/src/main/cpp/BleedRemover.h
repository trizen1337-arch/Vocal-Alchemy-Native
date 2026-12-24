#pragma once

#include <vector>

// Takes the beat back out of a take that was sung without headphones.
//
// What the phone played is known to the sample. What it sounded like by the
// time it reached the microphone (late, coloured by the speaker, with the
// room on it) is worked out from the take: whatever in the recording follows
// the playback is playback. Moments and frequencies where the voice is loud
// say little about that and count little, so the gaps between words teach it
// and no recording of an empty room is needed. The voice is not modelled,
// filtered or rebuilt; the predicted beat is subtracted from it, and what the
// prediction leaves (a phone speaker distorts) is turned down a little where
// the voice isn't.
struct BleedResult {
    bool found = false;       // false: nothing was changed
    float delayMs = 0.0f;     // from playback to microphone
    float reducedDb = 0.0f;   // by how much the beat went down between the words
};

// [mic] is changed in place; [left] and [right] are what was played, as long
// as it and started with it, and are used up. Offline: allocates, and takes
// seconds a minute.
BleedResult removeBleed(std::vector<float>& mic, std::vector<float> left, std::vector<float> right, int sampleRate);
