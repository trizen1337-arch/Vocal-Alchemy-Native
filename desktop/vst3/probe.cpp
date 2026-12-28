// CI fixture only. A known gain and delay check loading and delay compensation.
#include <juce_audio_processors/juce_audio_processors.h>
using namespace juce;
class Probe : public AudioProcessor {
    float last[2]{};
public:
    Probe() : AudioProcessor(BusesProperties().withInput("In", AudioChannelSet::stereo(), true)
                                            .withOutput("Out", AudioChannelSet::stereo(), true)) {}
    const String getName() const override { return "Deivox Probe"; }
    void prepareToPlay(double, int) override { last[0] = last[1] = 0; setLatencySamples(1); }
    void releaseResources() override {}
    void processBlock(AudioBuffer<float>& audio, MidiBuffer&) override {
        for (int c = 0; c < 2; ++c)
            for (int i = 0; i < audio.getNumSamples(); ++i) {
                const auto x = audio.getSample(c, i);
                audio.setSample(c, i, last[c] * 0.5f);
                last[c] = x;
            }
    }
    bool hasEditor() const override { return false; }
    AudioProcessorEditor* createEditor() override { return nullptr; }
    bool acceptsMidi() const override { return false; }
    bool producesMidi() const override { return false; }
    double getTailLengthSeconds() const override { return 0; }
    int getNumPrograms() override { return 1; }
    int getCurrentProgram() override { return 0; }
    void setCurrentProgram(int) override {}
    const String getProgramName(int) override { return {}; }
    void changeProgramName(int, const String&) override {}
    void getStateInformation(MemoryBlock& b) override { b.append("gain", 4); }
    void setStateInformation(const void*, int) override {}
};
AudioProcessor* JUCE_CALLTYPE createPluginFilter() { return new Probe(); }
