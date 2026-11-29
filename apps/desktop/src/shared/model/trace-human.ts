// A hand following a line: an agent's pen or mouse stroke along a given route (drawing, tracing, a signature path).
// The route is the intent; the hand's own habits shape how it is travelled: a speed that rises and falls along the
// stroke and slows in curves, and a slow sideways wander around the line, all with the size the recorded hand has
// (trace-human-data.ts, fitted from the person's own strokes). pace 1 = the recorded speed; it multiplies the duration.
// Owns: arc-length timing and the sideways wander. Never: timers, input, DOM or I/O, and nothing tuned to pass bot checks.

import { TRACE } from './trace-human-data.ts';
import type { Pt, Step } from './pointer-human.ts';

const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));
const finite = (p: Pt) => Number.isFinite(p.x) && Number.isFinite(p.y);

/**
 * The timed path along `route` (at least two finite points). The first step is the route's start, the last its end
 * (t only grows, whole ms); between them the pointer deviates sideways by a smooth, bounded wander.
 */
export function planStroke(route: readonly Pt[], options: { pace?: number; seed?: number; stepMs?: number }, random: () => number): Step[] {
  const pts = route.filter(finite);
  if (pts.length < 2) return pts.length ? [{ x: pts[0]!.x, y: pts[0]!.y, t: 0 }] : [];
  const cum = [0];
  for (let i = 1; i < pts.length; i += 1) cum.push(cum[i - 1]! + Math.hypot(pts[i]!.x - pts[i - 1]!.x, pts[i]!.y - pts[i - 1]!.y));
  const L = cum[cum.length - 1]!;
  if (!(L >= 1)) return [{ x: pts[0]!.x, y: pts[0]!.y, t: 0 }];
  const pace = clamp(Number.isFinite(options.pace) ? options.pace! : 1, 0.25, 4);
  const stepMs = Math.max(4, Number.isFinite(options.stepMs) ? options.stepMs! : 8);
  const at = (s: number) => {
    let i = 1;
    while (i < cum.length - 1 && cum[i]! < s) i += 1;
    const seg = cum[i]! - cum[i - 1]! || 1, f = clamp((s - cum[i - 1]!) / seg, 0, 1);
    const a = pts[i - 1]!, b = pts[i]!;
    return { x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f, nx: -(b.y - a.y) / seg, ny: (b.x - a.x) / seg };
  };
  // Curvature at a point: the turning angle over a window of about 20 px.
  const kappa = (s: number) => {
    const w = Math.min(20, L / 4), p0 = at(Math.max(0, s - w)), p1 = at(s), p2 = at(Math.min(L, s + w));
    const a1 = Math.atan2(p1.y - p0.y, p1.x - p0.x), a2 = Math.atan2(p2.y - p1.y, p2.x - p1.x);
    let d = Math.abs(a2 - a1);
    if (d > Math.PI) d = 2 * Math.PI - d;
    return d / (2 * w);
  };
  const base = Math.exp(TRACE.speedLaw.a) * Math.pow(L, TRACE.speedLaw.b) / pace; // px/s along the line
  // Speed along the stroke: ramps at both ends, slower in curves, a smooth multiplicative wobble.
  const ds = 2;
  const n = Math.ceil(L / ds);
  const wobble: number[] = [];
  let w = 0;
  const rho = Math.exp(-ds / 40);
  for (let i = 0; i <= n; i += 1) {
    w = rho * w + Math.sqrt(1 - rho * rho) * gauss(random);
    wobble.push(Math.exp(w * TRACE.speedCv * 0.8));
  }
  const speed: number[] = [];
  const ramp = Math.max(12, 0.08 * L);
  for (let i = 0; i <= n; i += 1) {
    const s = Math.min(L, i * ds);
    const edge = Math.min(1, Math.min(s, L - s) / ramp);
    const lift = 0.25 + 0.75 * edge * edge * (3 - 2 * edge);
    const curve = Math.pow(clamp(kappa(s) / 0.01, 0.2, 5), TRACE.kappaSlope);
    speed.push(Math.max(5, base * lift * curve * wobble[i]!));
  }
  // Integrate time along the stroke, then scale so the mean speed is the fitted one.
  const time: number[] = [0];
  for (let i = 1; i <= n; i += 1) time.push(time[i - 1]! + ds / (0.5 * (speed[i]! + speed[i - 1]!)) * 1000);
  const scale = (L / base * 1000) / time[n]!;
  // Sideways wander around the line (AR(1) over arc length), zero at both ends.
  // Smooth wander: white noise blurred over about the fitted correlation length, scaled to the fitted size, zero at both ends.
  const win = Math.max(3, Math.round(TRACE.errCorrPx / ds / 2));
  let noise = Array.from({ length: n + 1 }, () => gauss(random));
  for (let pass = 0; pass < 3; pass += 1) {
    const sum = [0];
    for (const v of noise) sum.push(sum[sum.length - 1]! + v);
    noise = noise.map((_, i) => { const a = Math.max(0, i - win), b = Math.min(noise.length, i + win + 1); return (sum[b]! - sum[a]!) / (b - a); });
  }
  const mean = noise.reduce((a, v) => a + v, 0) / noise.length;
  const sd = Math.sqrt(noise.reduce((a, v) => a + (v - mean) ** 2, 0) / noise.length) || 1;
  const wander = noise.map((v, i) => {
    const s = Math.min(L, i * ds);
    return ((v - mean) / sd) * TRACE.errSigmaPx * Math.min(1, s / 10, (L - s) / 10);
  });
  const total = time[n]! * scale;
  const steps: Step[] = [];
  let lastT = 0;
  for (let t = stepMs; t < total - 1; t += stepMs + (random() - 0.5) * 3) {
    const target = t / scale;
    let lo = 0, hi = n;
    while (lo < hi) { const mid = (lo + hi) >> 1; if (time[mid]! < target) lo = mid + 1; else hi = mid; }
    const i = Math.min(n, lo), i0 = Math.max(0, i - 1);
    const f = i === i0 ? 0 : clamp((target - time[i0]!) / (time[i]! - time[i0]! || 1), 0, 1);
    const s = Math.min(L, (i0 + f) * ds), p = at(s), off = wander[i0]! + (wander[i]! - wander[i0]!) * f;
    const tt = Math.max(lastT + 1, Math.round(t));
    steps.push({ x: p.x + p.nx * off, y: p.y + p.ny * off, t: tt });
    lastT = tt;
  }
  const end = pts[pts.length - 1]!;
  steps.push({ x: end.x, y: end.y, t: Math.max(lastT + 1, Math.round(total)) });
  return steps;
}

function gauss(random: () => number): number {
  return Math.sqrt(-2 * Math.log(Math.max(1e-9, random()))) * Math.cos(2 * Math.PI * random());
}
