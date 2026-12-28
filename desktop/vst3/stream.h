// The JUCE message thread owns editor and state. The pipe thread services
// audio without making Electron or the worklet wait on plug-in code.
#include <thread>
struct LiveWindow : DocumentWindow {
    LiveWindow(AudioPluginInstance& fx) : DocumentWindow("Deivox  /  " + fx.getName(), Colour(0xff101626), closeButton) {
        setUsingNativeTitleBar(true);
        auto* editor = fx.createEditorIfNeeded();
        if (!editor) editor = new GenericAudioProcessorEditor(fx);
        setContentOwned(editor, true);
        centreWithSize(getWidth(), getHeight());
        setVisible(true);
    }
    void closeButtonPressed() override { setVisible(false); }
};
struct Stream : private Timer {
    Render live, bounce;
    File state, plugin;
    int rate = 0, latency = 0;
    bool instrument = false;
    std::unique_ptr<LiveWindow> editor;
    MemoryBlock previous;
    std::thread worker;
    struct Header { uint32_t op, id, frames, flags; };
    static bool transfer(void* data, DWORD size, bool sending) {
        auto h = GetStdHandle(sending ? STD_OUTPUT_HANDLE : STD_INPUT_HANDLE);
        auto* p = static_cast<char*>(data);
        while (size) {
            DWORD n = 0;
            if (!(sending ? WriteFile(h, p, size, &n, nullptr) : ReadFile(h, p, size, &n, nullptr)) || !n) return false;
            p += n;
            size -= n;
        }
        return true;
    }
    void timerCallback() override {
        MemoryBlock next;
        live.fx->getStateInformation(next);
        if (next.getSize() && next != previous && next.getSize() <= 16777216 &&
            state.replaceWithData(next.getData(), next.getSize())) previous = next;
    }
    bool start(const StringArray& args) {
        instrument = args[0] == "--instrument";
        plugin = File(args[1]);
        state = File(args[2]);
        rate = args[3].getIntValue();
        if (rate < 8000 || rate > 192000 || live.open(plugin, rate, 128, instrument).isNotEmpty()) return false;
        if (state.existsAsFile()) {
            if (state.getSize() > 16777216 || !state.loadFileAsData(previous)) return false;
            live.fx->setStateInformation(previous.getData(), int(previous.getSize()));
        }
        live.fx->setNonRealtime(false);
        live.fx->prepareToPlay(rate, 128);
        latency = live.fx->getLatencySamples();
        if (latency < 0 || latency > 2047) return false;
        startTimer(1500);
        worker = std::thread([this] {
            run();
            MessageManager::callAsync([] { JUCEApplication::quit(); });
        });
        return true;
    }
    static void* snapshot(void* ptr) {
        auto& s = *static_cast<Stream*>(ptr);
        if (s.bounce.fx) {
            s.bounce.fx->releaseResources();
            s.bounce.fx.reset();
        }
        if (s.bounce.open(s.plugin, s.rate, 4096, s.instrument).isNotEmpty()) { s.bounce.fx.reset(); return nullptr; }
        MemoryBlock data;
        s.live.fx->getStateInformation(data);
        if (data.getSize()) s.bounce.fx->setStateInformation(data.getData(), int(data.getSize()));
        s.bounce.fx->setNonRealtime(true);
        s.bounce.fx->prepareToPlay(s.rate, 4096);
        s.bounce.fx->reset();
        return ptr;
    }
    void run() {
        Header h{0, uint32_t(latency), 0, 0};
        if (!transfer(&h, sizeof(h), true)) return;
        float interleaved[8192];
        AudioBuffer<float> audio(2, 4096);
        MidiBuffer events;
        while (transfer(&h, sizeof(h), false)) {
            if (h.op == 4) return;
            if (h.op == 3) {
                MessageManager::callAsync([this] {
                    if (!editor) editor = std::make_unique<LiveWindow>(*live.fx);
                    editor->setVisible(true);
                    editor->toFront(true);
                });
                continue;
            }
            if ((h.op != 1 && h.op != 2) || !h.frames || h.frames > (h.op == 1 ? 128u : 4096u)) return;
            if (!transfer(interleaved, h.frames * 8, false)) return;
            events.clear();
            const unsigned count = h.flags >> 1;
            if (count > 8192 || (count && !instrument)) return;
            uint8_t midi[8192 * 4];
            if (count && !transfer(midi, count * 4, false)) return;
            for (unsigned i = 0; i < count; ++i) {
                auto* e = midi + 4*i;
                const unsigned offset = e[0] | (unsigned(e[1]) << 8);
                if (offset >= h.frames || e[2] > 127 || e[3] > 127) return;
                events.addEvent(e[3] ? MidiMessage::noteOn(1, e[2], e[3]) : MidiMessage::noteOff(1, e[2]), int(offset));
            }
            if (h.op == 2 && (h.flags & 1) && !MessageManager::getInstance()->callFunctionOnMessageThread(snapshot, this)) {
                h.op = 5; h.frames = 0;
                if (!transfer(&h, sizeof(h), true)) return;
                continue;
            }
            auto* fx = (h.op == 1 ? live : bounce).fx.get();
            if (!fx || fx->getLatencySamples() != latency) return;
            audio.setSize(2, int(h.frames), false, false, true);
            for (unsigned i = 0; i < h.frames; ++i)
                for (int c = 0; c < 2; ++c) audio.setSample(c, i, interleaved[i*2+c]);
            if (instrument) audio.clear();
            fx->processBlock(audio, events);
            for (unsigned i = 0; i < h.frames; ++i)
                for (int c = 0; c < 2; ++c) {
                    auto x = audio.getSample(c, i);
                    if (!std::isfinite(x)) return;
                    interleaved[i*2+c] = x;
                }
            if (!transfer(&h, sizeof(h), true) || !transfer(interleaved, h.frames * 8, true)) return;
        }
    }
    ~Stream() override {
        stopTimer();
        if (worker.joinable()) {
            worker.join();
            editor.reset();
            timerCallback();
            live.fx->releaseResources();
            if (bounce.fx) bounce.fx->releaseResources();
        }
    }
};
