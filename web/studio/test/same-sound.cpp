// The app's engine as a phone runs it, mixing what a list on its input says:
//   out.wav in.wav fadeIn gain pan plugin value value ...   (one mix a line)
#include <iostream>
#include <sstream>
#include "EffectHost.h"
#include "Mixdown.h"
int main() {
    EffectHost::instance().scan("");
    std::string line;
    while (std::getline(std::cin, line)) {
        std::istringstream s(line);
        std::string out, in, id;
        int64_t fade; float gain, pan, v;
        s >> out >> in >> fade >> gain >> pan >> id;
        MixdownTrack t;
        t.id = 1; t.gain = gain; t.pan = pan; t.name = "a";
        t.clips = {{in, 0, 96000, 480, fade, 4800, 1.0f}};
        if (id != "-") {
            t.effectIds = {id}; t.effectBypasses = {0}; t.effectMixes = {1.0f}; t.effectValues = {{}};
            while (s >> v) t.effectValues[0].push_back(v);
        }
        MixdownTrack master; master.id = -1;
        MixdownOptions o; o.format = WavWriter::Format::Float32; o.exactFrames = 120000;
        const std::string e = renderMixdown({t}, master, {}, {}, 48000, out, o);
        if (!e.empty()) { std::cerr << id << ": " << e << "\n"; return 1; }
    }
}
