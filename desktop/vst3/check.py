"""Use a generated test signal to exercise VST3 loading and rendering on Windows."""
import pathlib, subprocess, wave, struct, tempfile
root = pathlib.Path('vst3/build')
host = root / 'DeivoxFX_artefacts/Release/DeivoxFX.exe'
probe = root / 'Probe_artefacts/Release/VST3/Probe.vst3'
if not host.exists():
    host = pathlib.Path('native/DeivoxFX.exe')
assert host.is_file() and probe.exists()
with tempfile.TemporaryDirectory() as folder:
    src = pathlib.Path(folder) / 'dry signal.wav'
    out = pathlib.Path(folder) / 'wet.wav'
    samples = [10000, -20000] * 2051
    with wave.open(str(src), 'wb') as f:
        f.setparams((2, 2, 48000, 0, 'NONE', ''))
        f.writeframes(struct.pack('<%dh' % len(samples), *samples))
    subprocess.run([host, src, out, probe.resolve(), '--test'], check=True, timeout=45)
    with wave.open(str(out), 'rb') as f:
        assert (f.getnframes(), f.getnchannels(), f.getsampwidth(), f.getframerate()) == (2051, 2, 3, 48000)
        data = f.readframes(2051)
        for i, value in enumerate(samples):
            got = int.from_bytes(data[i*3:i*3+3], 'little', signed=True)
            assert abs(got - value * 128) < 4, (i, got)
print('Stereo VST3 gain, delay compensation and final partial block passed')

# Same binary protocol the packaged mixer uses. Check that export starts
# from a fresh processor without disturbing the live instance's delay line.
with tempfile.TemporaryDirectory() as folder:
    def header(*values):
        return struct.pack('<4I', *values)
    state = pathlib.Path(folder) / 'saved.state'
    for run in range(2):
        cmd = [host, '--insert', probe.resolve(), state, '48000']
        data = header(1, 1, 128, 0) + struct.pack('<256f', *([0.25, -0.5]*128))
        data += header(2, 2, 4096, 1) + struct.pack('<8192f', *([0.25, -0.5]*4096))
        data += header(1, 3, 128, 0) + bytes(1024) + header(4, 0, 0, 0)
        reply = subprocess.run(cmd, input=data, capture_output=True, timeout=35, check=True).stdout
        assert reply[:16] == header(0, 1, 0, 0), reply[:64]
        assert struct.unpack_from('<4f', reply, 32) == (0, 0, .125, -.25)
        assert struct.unpack_from('<4f', reply, 1072) == (0, 0, .125, -.25)
        assert struct.unpack_from('<4f', reply, 33856) == (.125, -.25, 0, 0)
        assert state.stat().st_size > 0
print('VST3 live stream, offline snapshot and restart passed')
with tempfile.TemporaryDirectory() as folder:
    synth = root / 'KeysProbe_artefacts/Release/VST3/KeysProbe.vst3'
    cmd = [host, '--instrument', synth.resolve(), pathlib.Path(folder)/'keys.bin', '48000']
    notes = struct.pack('<HBBHBB', 17, 60, 127, 96, 60, 0)
    data = b''.join(header(op, 1, 128, 4 + (op == 2)) + bytes(1024) + notes for op in (1,2))
    reply = subprocess.run(cmd, input=data + header(4,0,0,0), capture_output=True, timeout=35, check=True).stdout
    for offset in (32, 1072):
        actual = struct.unpack_from('<256f', reply, offset)
        assert actual == (0.,0.)*17 + (1.,-1.)*79 + (0.,0.)*32, actual[:42]
print('VST3 instrument received sample-accurate live and offline MIDI')
