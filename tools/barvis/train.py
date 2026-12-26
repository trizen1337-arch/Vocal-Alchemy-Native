"""Trains the small ear: train.py <lines.tsv from Dump.kt> <ear.bin>

One hidden layer: pieces of words, hashed to 4096 places, to 32 numbers, to
one of the things Barvis can be asked for. Needs numpy and scipy. Under a
minute, and the same lines give the same file.
"""
import sys
import numpy as np
import scipy.sparse as sp

PLACES, WIDE = 4096, 32

rows = [l.rstrip("\n").split("\t") for l in open(sys.argv[1], encoding="utf8")]
ids = sorted({want for _, want, _ in rows})
at = {k: i for i, k in enumerate(ids)}
r, c, v = [], [], []
for i, (_, _, pieces) in enumerate(rows):
    p = [int(x) for x in pieces.split()]
    for x in p:
        r.append(i); c.append(x); v.append(1 / np.sqrt(len(p)))
X = sp.csr_matrix((v, (r, c)), shape=(len(rows), PLACES), dtype=np.float32)
y = np.array([at[want] for _, want, _ in rows])
# What somebody wrote counts as much as all nine that were made from a cue.
w = np.array([3.0 if kind == "said" else 1 / 3 for kind, _, _ in rows], np.float32)


def fit(epochs=25, l2=2e-5, lr=0.03, drop=0.25, batch=128):
    rng = np.random.default_rng(0)
    A = rng.normal(0, 0.1, (PLACES, WIDE)).astype(np.float32)
    H = rng.normal(0, 0.1, (len(ids), WIDE)).astype(np.float32)
    b = np.zeros(len(ids), np.float32)
    P = [A, H, b]
    m, u, t = [np.zeros_like(p) for p in P], [np.zeros_like(p) for p in P], 0
    for e in range(epochs):
        order, step = rng.permutation(len(rows)), lr * (1 - e / epochs) + 1e-4
        for s in range(0, len(rows), batch):
            i = order[s:s + batch]
            x = X[i]
            h = np.asarray(x @ A)
            mask = (rng.random(h.shape) > drop) / (1 - drop)
            hd = h * mask
            z = hd @ H.T + b
            z -= z.max(1, keepdims=True)
            g = np.exp(z)
            g /= g.sum(1, keepdims=True)
            g[np.arange(len(i)), y[i]] -= 1
            g *= w[i][:, None] / len(i)
            G = [np.asarray(x.T @ ((g @ H) * mask)) + l2 * A, g.T @ hd + l2 * H, g.sum(0)]
            t += 1
            for k in range(3):
                m[k] = 0.9 * m[k] + 0.1 * G[k]
                u[k] = 0.99 * u[k] + 0.01 * G[k] ** 2
                P[k] -= step * (m[k] / (1 - 0.9 ** t)) / (np.sqrt(u[k] / (1 - 0.99 ** t)) + 1e-7)
    return A, H, b


A, H, b = fit()
qa, qh = np.abs(A).max() / 127, np.abs(H).max() / 127
small = lambda M, q: np.clip(np.round(M / q), -127, 127).astype(np.int8).tobytes()
head = "\t".join(["BRV1", str(PLACES), str(WIDE), repr(float(qa * qh)), " ".join(ids), " ".join("%.3f" % x for x in b)]) + "\n"
with open(sys.argv[2], "wb") as f:
    f.write(head.encode() + small(A, qa) + small(H, qh))
print(f"{len(rows)} lines, {len(ids)} things")
