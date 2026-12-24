// Vocal Alchemy replacement for the two FFTW3 calls the fat1 Retuner makes.
//
// Copyright (C) 2026 Vocal Alchemy contributors
// SPDX-License-Identifier: GPL-3.0-or-later
//
// fat1 links libfftw3f for one forward real FFT and one inverse real FFT of a
// fixed power-of-two length (2048 at 44.1/48 kHz). Building FFTW for every
// Android ABI is a lot of weight for that, so this is a small radix-2 FFT with
// exactly FFTW's conventions: r2c gives X[k] = sum x[n] e^{-2 pi i k n / N} for
// k = 0..N/2, and c2r is the unnormalised inverse of a Hermitian spectrum.
// All tables and scratch are allocated in the constructor; execute calls do no
// allocation, so they are safe in the audio callback.

#ifndef VA_RETUNER_FFT_H
#define VA_RETUNER_FFT_H

#include <cmath>
#include <vector>

namespace LV2AT {

typedef float fft_complex[2];

class RetunerFft {
public:
	explicit RetunerFft (int n)
	    : _n (n), _bits (0), _re (n), _im (n), _cos (n / 2), _sin (n / 2), _rev (n)
	{
		while ((1 << _bits) < n)
			++_bits;
		for (int i = 0; i < n / 2; ++i) {
			const double a = 2.0 * M_PI * i / n;
			_cos[i] = (float)cos (a);
			_sin[i] = (float)sin (a);
		}
		for (int i = 0; i < n; ++i) {
			int r = 0;
			for (int b = 0; b < _bits; ++b)
				if (i & (1 << b))
					r |= 1 << (_bits - 1 - b);
			_rev[i] = r;
		}
	}

	// Forward real-to-complex, out has n/2 + 1 bins.
	void r2c (const float* in, fft_complex* out)
	{
		for (int i = 0; i < _n; ++i) {
			_re[_rev[i]] = in[i];
			_im[_rev[i]] = 0.0f;
		}
		transform (-1.0f);
		for (int k = 0; k <= _n / 2; ++k) {
			out[k][0] = _re[k];
			out[k][1] = _im[k];
		}
	}

	// Inverse complex-to-real, unnormalised (FFTW_BACKWARD convention).
	void c2r (const fft_complex* in, float* out)
	{
		const int h = _n / 2;
		for (int k = 0; k <= h; ++k) {
			_re[_rev[k]] = in[k][0];
			_im[_rev[k]] = in[k][1];
		}
		for (int k = h + 1; k < _n; ++k) {
			_re[_rev[k]] = in[_n - k][0];
			_im[_rev[k]] = -in[_n - k][1];
		}
		transform (1.0f);
		for (int i = 0; i < _n; ++i)
			out[i] = _re[i];
	}

private:
	// In-place iterative radix-2 on bit-reversed input. sign -1 forward, +1 inverse.
	void transform (float sign)
	{
		for (int len = 2; len <= _n; len <<= 1) {
			const int half = len >> 1;
			const int step = _n / len;
			for (int s = 0; s < _n; s += len) {
				for (int j = 0; j < half; ++j) {
					const float wr = _cos[j * step];
					const float wi = sign * _sin[j * step];
					const int   a  = s + j;
					const int   b  = a + half;
					const float tr = _re[b] * wr - _im[b] * wi;
					const float ti = _re[b] * wi + _im[b] * wr;
					_re[b] = _re[a] - tr;
					_im[b] = _im[a] - ti;
					_re[a] += tr;
					_im[a] += ti;
				}
			}
		}
	}

	int                _n;
	int                _bits;
	std::vector<float> _re, _im, _cos, _sin;
	std::vector<int>   _rev;
};

} // namespace LV2AT

#endif
