// c++ -std=c++17 -I../../app/src/main/cpp live-test.cpp -o /tmp/live-test && /tmp/live-test
#include "LiveInsert.h"
#include "MixGraph.h"
#include <cassert>
#include <limits>

int main() {
    LiveInsert insert;
    assert(!insert.prepare(1, 4090, 6));
    assert(insert.prepare(2, 1, 0));
    MixGraph::Latency latency;
    latency.add(false, insert.latency());
    assert(latency.wait(false, 0) == 257);
    assert(latency.wait(false, insert.latency()) == 0);
    LiveInsert::Audio voice{}, bus{}, master{};
    MixGraph graph;
    auto a = std::make_shared<Routing>();
    auto b = std::make_shared<Routing>();
    b->bus = true;
    a->sends.push_back({2, 0.5f, true, {}});
    graph.add(1, voice.data(), a);
    graph.add(2, bus.data(), b);
    graph.connect();
    graph.paths();
    LiveInsert::Packet packet{};
    float last[2]{};
    for (int i = 0; i < 10000; ++i) {
        for (int j = 0; j < 128; ++j) {
            float value = float((i * 128 + j) % 256) / 256;
            voice[2*j] = value;
            voice[2*j+1] = -value;
        }
        const bool ok = insert.process(voice.data(), i == 6 || i == 7);
        // Simulate an effect with a one-frame delay and -6 dB of gain.
        assert(insert.take(packet));
        for (int j = 0; j < 256; ++j) {
            auto sample = packet.audio[j];
            packet.audio[j] = last[j%2] * 0.5f;
            last[j%2] = sample;
        }
        if (i == 9) packet.audio[4] = std::numeric_limits<float>::quiet_NaN();
        if (i != 8) assert(insert.returnProcessed(packet));
        assert(ok == (i >= 2 && i != 10 && i != 11));
        bus.fill(0); master.fill(0);
        MixGraph::mix(graph[0], master.data(), 128, {i*128}, 0.25f, 0);
        MixGraph::mix(graph[1], master.data(), 128, {i*128}, 1, 0);
        if (i < 3 || i == 6 || i == 8 || i == 12) continue;
        for (int j = 0; j < 128; ++j) {
            float aligned = float((i*128+j-257) % 256) / 256;
            float expected = aligned * (i == 7 || !ok ? 1.f : 0.5f);
            assert(bus[2*j] == expected * 0.5f);
            assert(master[2*j] == expected * 0.75f);
            assert(master[2*j+1] == -master[2*j]);
        }
    }
    // A stopped helper cannot stall the mixer, even after both queues fill.
    for (int i = 0; i < 1000; ++i) {
        voice.fill(0.25f);
        insert.process(voice.data(), false);
        if (i > 3) assert(voice[0] == 0.25f);
    }
}
