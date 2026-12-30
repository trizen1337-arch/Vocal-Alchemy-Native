import test from 'node:test';
import assert from 'node:assert/strict';
import { MAX_ZOOM, cropView, gesture, initialState, matrixFor, moveBy, rotate, settle, turnedSize, unchanged, zoomAt } from '../public/js/picture-crop.js';

const near = (a, b, eps = 1e-6) => assert.ok(Math.abs(a - b) <= eps, `${a} is not close to ${b}`);
const FRAME = [512, 512], BANNER = [1500, 560];
const pointAt = (v, turn) => {
  const x = v.cx - v.rw / 2, y = v.cy - v.rh / 2;
  return turn === 1 ? [y, -x] : turn === 2 ? [-x, -y] : turn === 3 ? [-y, x] : [x, y];
};
const mapped = ([a, b, c, d, e, f], [u, v]) => [a * u + c * v + e, b * u + d * v + f];

test('a crop covers its frame from the middle with no empty edge', () => {
  for (const [source, frame, turns] of [[[1200, 800], FRAME, [0, 1, 2, 3]], [[300, 2000], BANNER, [0, 1, 2, 3]], [[1500, 560], BANNER, [0]], [[512, 512], FRAME, [0]]]) {
    for (const turn of turns) {
      for (const zoom of [1, 1.3, 2, MAX_ZOOM]) {
        const state = settle({ ...initialState(), turn, zoom }, source, frame), v = cropView(state, source, frame);
        const [rw, rh] = turnedSize(source, turn);
        near(v.rw, rw); near(v.rh, rh); near(v.sw, frame[0] * Math.min(rw / frame[0], rh / frame[1]) / v.zoom); near(v.sh, frame[1] * Math.min(rw / frame[0], rh / frame[1]) / v.zoom);
        assert.ok(v.x >= -1e-9 && v.y >= -1e-9, 'starts inside the picture');
        assert.ok(v.x + v.sw <= rw + 1e-9 && v.y + v.sh <= rh + 1e-9, 'ends inside the picture');
        near(v.sw / v.sh, frame[0] / frame[1]);
      }
    }
  }
});

test('dragging cannot leave an empty edge at any zoom or turn', () => {
  const source = [1400, 700];
  for (let turn = 0; turn < 4; turn++) for (const zoom of [1, 2, MAX_ZOOM]) {
    let state = settle({ zoom, x: 0.5, y: 0.5, turn }, source, BANNER);
    for (const [dx, dy] of [[5000, 5000], [-5000, -5000], [100, -300]]) {
      state = moveBy(state, dx, dy, 500, 200, source, BANNER);
      const v = cropView(state, source, BANNER), [rw, rh] = turnedSize(source, turn);
      assert.ok(v.x >= -1e-9 && v.y >= -1e-9 && v.x + v.sw <= rw + 1e-9 && v.y + v.sh <= rh + 1e-9);
    }
  }
});

test('zooming keeps the point under the fingers and clamps the zoom', () => {
  const source = [1000, 1000], before = cropView(initialState(), source, FRAME);
  const after = cropView(zoomAt(initialState(), 2, 0.3, 0.7, source, FRAME), source, FRAME);
  near(after.x + 0.3 * after.sw, before.x + 0.3 * before.sw);
  near(after.y + 0.7 * after.sh, before.y + 0.7 * before.sh);
  assert.equal(cropView(zoomAt(initialState(), 99, 0.5, 0.5, source, FRAME), source, FRAME).zoom, MAX_ZOOM);
  assert.equal(cropView(zoomAt(initialState(), 0.1, 0.5, 0.5, source, FRAME), source, FRAME).zoom, 1);
});

test('a pinch and drag keeps its point under the moved midpoint', () => {
  const source = [1000, 1000], before = cropView(initialState(), source, FRAME);
  const state = gesture(initialState(), { fromX: 0.4, fromY: 0.6, toX: 0.55, toY: 0.45, factor: 1.5 }, source, FRAME);
  const after = cropView(state, source, FRAME);
  near(after.x + 0.55 * after.sw, before.x + 0.4 * before.sw);
  near(after.y + 0.45 * after.sh, before.y + 0.6 * before.sh);
  assert.ok(Math.abs(after.zoom - 1.5) < 1e-9);
});

test('turning keeps the subject in the middle and four turns return', () => {
  const source = [1200, 800], start = settle(zoomAt(initialState(), 2, 0.5, 0.5, source, FRAME), source, FRAME);
  let state = start;
  const before = cropView(start, source, FRAME), [ox, oy] = pointAt(before, 0);
  for (let i = 0; i < 4; i++) {
    state = rotate(state, 1, source, FRAME);
    const now = cropView(state, source, FRAME), [x, y] = pointAt(now, now.turn);
    near(x, ox, 1e-4); near(y, oy, 1e-4);
  }
  assert.equal(state.turn, 0);
  const end = cropView(state, source, FRAME);
  near(end.x, before.x, 1e-4); near(end.y, before.y, 1e-4); near(end.zoom, before.zoom);
  assert.equal(rotate(state, -1, source, FRAME).turn, 3);
});

test('rotation maps the whole picture into the frame, clockwise', () => {
  const source = [1200, 800];
  for (const turn of [0, 1, 2, 3]) {
    const v = cropView(settle({ ...initialState(), turn }, source, FRAME), source, FRAME), m = matrixFor(v, source, FRAME[0]);
    const corners = [[0, 0], [source[0], 0], [0, source[1]], source].map((p) => mapped(m, p));
    const xs = corners.map((p) => p[0]), ys = corners.map((p) => p[1]);
    assert.ok(Math.min(...xs) <= 1e-6 && Math.max(...xs) >= FRAME[0] - 1e-6);
    assert.ok(Math.min(...ys) <= 1e-6 && Math.max(...ys) >= FRAME[1] - 1e-6);
    assert.ok(Math.max(...xs) - Math.min(...xs) >= FRAME[0] - 1e-4);
    assert.ok(Math.max(...ys) - Math.min(...ys) >= FRAME[1] - 1e-4);
    const centre = mapped(m, [source[0] / 2, source[1] / 2]);
    near(centre[0], FRAME[0] / 2, 1e-4); near(centre[1], FRAME[1] / 2, 1e-4);
  }
});

test('an untouched picture is recognised after turns that add up to none', () => {
  const source = [1200, 800];
  assert.equal(unchanged(initialState(), source, FRAME), true);
  assert.equal(unchanged(rotate(initialState(), 1, source, FRAME), source, FRAME), false);
  assert.equal(unchanged(rotate(rotate(initialState(), 1, source, FRAME), -1, source, FRAME), source, FRAME), true);
  assert.equal(unchanged(settle({ zoom: 2, x: 0.5, y: 0.5, turn: 0 }, source, FRAME), source, FRAME), false);
  assert.equal(unchanged(moveBy(initialState(), 50, 0, 300, 300, source, FRAME), source, FRAME), false);
});
