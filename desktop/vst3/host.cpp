// One local VST3 per process. Never load plug-in code into Electron.
#include <juce_audio_utils/juce_audio_utils.h>
#include <windows.h>
#include <mmsystem.h>
using namespace juce;
constexpr int block = 512;
using Plugin = std::unique_ptr<AudioPluginInstance>;

struct Render {
    WavAudioFormat wav;
    std::unique_ptr<AudioFormatReader> source;
    Plugin fx;
    File output;
    String load(const File& in, const File& out, const File& path) {
        output = out;
        source.reset(wav.createReaderFor(in.createInputStream().release(), true));
        if (!source || source->numChannels < 1 || source->numChannels > 2 ||
            source->sampleRate < 8000 || source->sampleRate > 192000 ||
            source->lengthInSamples <= 0 || source->lengthInSamples > source->sampleRate * 1800)
            return "Choose a mono or stereo WAV up to 30 minutes long.";
        return open(path, source->sampleRate, block);
    }
    String open(const File& path, double rate, int size, bool instrument = false) {
        AudioPluginFormatManager manager;
        auto* format = new VST3PluginFormat();
        manager.addFormat(format);
        OwnedArray<PluginDescription> types;
        format->findAllTypesForFile(types, path.getFullPathName());
        String reason;
        for (auto* type : types) {
            if (type->isInstrument != instrument) continue;
            fx = manager.createPluginInstance(*type, rate, size, reason);
            if (!fx) continue;
            fx->disableNonMainBuses();
            auto layout = fx->getBusesLayout();
            if (layout.outputBuses.isEmpty() || (!instrument && layout.inputBuses.isEmpty())) continue;
            if (!layout.inputBuses.isEmpty())
                layout.inputBuses.getReference(0) = instrument ? AudioChannelSet::disabled() : AudioChannelSet::stereo();
            layout.outputBuses.getReference(0) = AudioChannelSet::stereo();
            if (fx->setBusesLayout(layout) && fx->getTotalNumInputChannels() == (instrument ? 0 : 2) &&
                fx->getTotalNumOutputChannels() == 2) return {};
        }
        return "No compatible stereo VST3 effect found. " + reason;
    }
    bool write(bool preview) {
        if (output.exists() && !output.deleteFile()) return false;
        auto stream = output.createOutputStream();
        if (!stream) return false;
        std::unique_ptr<AudioFormatWriter> writer(wav.createWriterFor(stream.get(), source->sampleRate, 2, 24, {}, 0));
        if (!writer) return false;
        stream.release();
        fx->setNonRealtime(true);
        fx->prepareToPlay(source->sampleRate, block);
        fx->reset();
        ScopeGuard done{[&] { fx->releaseResources(); }};
        int skip = fx->getLatencySamples();
        if (skip < 0 || skip > source->sampleRate * 10) return false;
        const auto tail = fx->getTailLengthSeconds();
        const auto extra = std::isfinite(tail) ? jlimit(0.0, 10.0, tail) : 10.0;
        const int64 length = preview ? jmin(source->lengthInSamples, int64(source->sampleRate * 15))
                                     : source->lengthInSamples + int64(extra * source->sampleRate);
        int64 remaining = length + skip;
        AudioBuffer<float> audio(2, block);
        MidiBuffer events;
        for (int64 pos = 0; remaining > 0; pos += block) {
            audio.clear();
            if (pos < source->lengthInSamples && !source->read(&audio, 0, block, pos, true, true)) return false;
            if (source->numChannels == 1) audio.copyFrom(1, 0, audio, 0, 0, block);
            events.clear();
            fx->processBlock(audio, events);
            const int n = int(jmin(remaining, int64(block))), start = jmin(skip, n);
            for (int c = 0; c < 2; ++c)
                for (int i = start; i < n; ++i)
                    if (!std::isfinite(audio.getSample(c, i))) return false;
            if (n > start && !writer->writeFromAudioSampleBuffer(audio, start, n - start)) return false;
            skip -= start;
            remaining -= n;
        }
        return writer->flush();
    }
};

static void stopSound() { PlaySoundW(nullptr, nullptr, 0); }
struct Window : DocumentWindow {
    Render& render;
    Component body;
    TextButton preview{"Preview first 15s"}, stop{"Stop"}, save{"Render WAV"};
    std::unique_ptr<AudioProcessorEditor> editor;
    Viewport view;
    Window(Render& r) : DocumentWindow("Deivox VST3  /  " + r.fx->getName(), Colour(0xff101626), closeButton), render(r) {
        setUsingNativeTitleBar(true);
        editor.reset(r.fx->createEditorIfNeeded());
        if (!editor) editor = std::make_unique<GenericAudioProcessorEditor>(*r.fx);
        view.setViewedComponent(editor.get(), false);
        body.addAndMakeVisible(view);
        for (auto* button : { &preview, &stop, &save }) body.addAndMakeVisible(button);
        stop.onClick = stopSound;
        preview.onClick = [this] { run(true); };
        save.onClick = [this] { run(false); };
        setContentNonOwned(&body, false);
        setResizable(true, false);
        setResizeLimits(460, 200, 4096, 4096);
        centreWithSize(jlimit(480, 1220, editor->getWidth() + 20), jlimit(250, 760, editor->getHeight() + 94));
        setVisible(true);
    }
    ~Window() override { stopSound(); clearContentComponent(); }
    void resized() override {
        DocumentWindow::resized();
        auto rect = body.getLocalBounds();
        auto buttons = rect.removeFromBottom(56).reduced(8);
        preview.setBounds(buttons.removeFromLeft(160));
        stop.setBounds(buttons.removeFromLeft(90));
        save.setBounds(buttons.removeFromRight(150));
        view.setBounds(rect);
    }
    void run(bool listen) {
        stopSound();
        const bool ok = render.write(listen);
        if (listen && ok) {
            if (!PlaySoundW(render.output.getFullPathName().toWideCharPointer(), nullptr, SND_FILENAME | SND_ASYNC | SND_NODEFAULT))
                preview.setButtonText("Preview unavailable");
            return;
        }
        JUCEApplication::getInstance()->setApplicationReturnValue(ok ? 0 : 3);
        JUCEApplication::quit();
    }
    void closeButtonPressed() override { JUCEApplication::quit(); }
};
#include "stream.h"
class Host : public JUCEApplication {
    std::unique_ptr<Stream> stream;
    Render render;
    std::unique_ptr<Window> window;
public:
    const String getApplicationName() override { return "DeivoxFX"; }
    const String getApplicationVersion() override { return "1"; }
    void initialise(const String&) override {
        setApplicationReturnValue(1);
        const auto args = getCommandLineParameterArray();
        if (args.size() == 4 && (args[0] == "--insert" || args[0] == "--instrument")) {
            stream = std::make_unique<Stream>();
            if (!stream->start(args)) { setApplicationReturnValue(2); quit(); }
            else setApplicationReturnValue(0);
            return;
        }
        if (args.size() < 3) { quit(); return; }
        auto error = render.load(File(args[0]), File(args[1]), File(args[2]));
        if (error.isNotEmpty()) { setApplicationReturnValue(2); quit(); return; }
        if (args.contains("--test")) {
            setApplicationReturnValue(render.write(false) ? 0 : 3);
            quit();
        } else window = std::make_unique<Window>(render);
    }
    void shutdown() override { stream.reset(); window.reset(); render.fx.reset(); }
};
START_JUCE_APPLICATION(Host)
