export const MAX_ZOOM = 6;

export const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
export const turnOf = (turn) => ((Math.round(turn) % 4) + 4) % 4;
export const turnedSize = ([w, h], turn) => (turnOf(turn) % 2 ? [h, w] : [w, h]);
export const initialState = () => ({ zoom: 1, x: 0.5, y: 0.5, turn: 0 });

function dimsOf(sourceSize, frameSize, turn, zoom) {
  const [rw, rh] = turnedSize(sourceSize, turn), [W, H] = frameSize, base = Math.min(rw / W, rh / H);
  return { rw, rh, sw: W * base / zoom, sh: H * base / zoom };
}

export function cropView(state, sourceSize, frameSize) {
  const turn = turnOf(state.turn), zoom = clamp(state.zoom, 1, MAX_ZOOM), { rw, rh, sw, sh } = dimsOf(sourceSize, frameSize, turn, zoom);
  const roomX = Math.max(0, rw - sw), roomY = Math.max(0, rh - sh);
  const x = clamp(clamp(state.x, 0, 1) * rw - sw / 2, 0, roomX);
  const y = clamp(clamp(state.y, 0, 1) * rh - sh / 2, 0, roomY);
  return { turn, zoom, rw, rh, sw, sh, x, y, cx: x + sw / 2, cy: y + sh / 2 };
}

export function settle(state, sourceSize, frameSize) {
  const v = cropView(state, sourceSize, frameSize);
  return { zoom: v.zoom, x: v.cx / v.rw, y: v.cy / v.rh, turn: v.turn };
}

export function moveBy(state, dx, dy, boxWidth, boxHeight, sourceSize, frameSize) {
  const v = cropView(state, sourceSize, frameSize), cur = settle(state, sourceSize, frameSize);
  const cx = v.cx - dx * v.sw / Math.max(1, boxWidth), cy = v.cy - dy * v.sh / Math.max(1, boxHeight);
  return settle({ ...cur, x: cx / v.rw, y: cy / v.rh }, sourceSize, frameSize);
}

export function zoomAt(state, zoom, ax, ay, sourceSize, frameSize) {
  const v = cropView(state, sourceSize, frameSize), z = clamp(zoom, 1, MAX_ZOOM);
  const pointX = v.x + clamp(ax, 0, 1) * v.sw, pointY = v.y + clamp(ay, 0, 1) * v.sh;
  const { rw, rh, sw, sh } = dimsOf(sourceSize, frameSize, v.turn, z);
  return settle({ turn: v.turn, zoom: z, x: (pointX + (0.5 - clamp(ax, 0, 1)) * sw) / rw, y: (pointY + (0.5 - clamp(ay, 0, 1)) * sh) / rh }, sourceSize, frameSize);
}

export function gesture(state, { fromX, fromY, toX, toY, factor = 1 }, sourceSize, frameSize) {
  const v = cropView(state, sourceSize, frameSize), z = clamp(v.zoom * factor, 1, MAX_ZOOM);
  const pointX = v.x + clamp(fromX, 0, 1) * v.sw, pointY = v.y + clamp(fromY, 0, 1) * v.sh;
  const { rw, rh, sw, sh } = dimsOf(sourceSize, frameSize, v.turn, z);
  return settle({ turn: v.turn, zoom: z, x: (pointX + (0.5 - clamp(toX, 0, 1)) * sw) / rw, y: (pointY + (0.5 - clamp(toY, 0, 1)) * sh) / rh }, sourceSize, frameSize);
}

function fromTurn(qx, qy, turn) {
  if (turn === 1) return [qy, -qx];
  if (turn === 2) return [-qx, -qy];
  if (turn === 3) return [-qy, qx];
  return [qx, qy];
}

function intoTurn(ox, oy, turn) {
  if (turn === 1) return [-oy, ox];
  if (turn === 2) return [-ox, -oy];
  if (turn === 3) return [oy, -ox];
  return [ox, oy];
}

export function rotate(state, direction, sourceSize, frameSize) {
  const v = cropView(state, sourceSize, frameSize), nextTurn = turnOf(v.turn + Math.sign(direction));
  const [ox, oy] = fromTurn(v.cx - v.rw / 2, v.cy - v.rh / 2, v.turn);
  const [qx, qy] = intoTurn(ox, oy, nextTurn), [rw, rh] = turnedSize(sourceSize, nextTurn);
  return settle({ zoom: v.zoom, turn: nextTurn, x: (rw / 2 + qx) / rw, y: (rh / 2 + qy) / rh }, sourceSize, frameSize);
}

export function unchanged(state, sourceSize, frameSize) {
  const a = settle(state, sourceSize, frameSize), b = settle(initialState(), sourceSize, frameSize);
  return a.turn === b.turn && Math.abs(a.zoom - b.zoom) < 1e-6 && Math.abs(a.x - b.x) < 1e-6 && Math.abs(a.y - b.y) < 1e-6;
}

export function matrixFor(view, sourceSize, outWidth) {
  const k = outWidth / view.sw, [w, h] = sourceSize, { x, y, turn } = view;
  if (turn === 1) return [0, k, -k, 0, k * (h - x), -k * y];
  if (turn === 2) return [-k, 0, 0, -k, k * (w - x), k * (h - y)];
  if (turn === 3) return [0, -k, k, 0, -k * x, k * (w - y)];
  return [k, 0, 0, k, -k * x, -k * y];
}
