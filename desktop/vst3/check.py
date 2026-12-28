"""Use a generated test signal to exercise VST3 loading and rendering on Windows."""
import pathlib, subprocess, wave, struct, tempfile
root = pathlib.Path('vst3/build')
host = root / 'DeivoxFX_artefacts/Release/DeivoxFX.exe'
probe = root / 'Probe_artefacts/Release/VST3/Probe.vst3'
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
