// How fast the agent's pointer moves in the person's own style: one factor, `pace`, that multiplies every duration of
// the human motion model (pointer-motion.ts, hold-human.ts, trace-human.ts, scroll-human.ts). 1 = as fast as the
// recorded hand; 0.5 = twice as fast; clamped to 0.25–4 like the planners do.
// The factor comes from, in this order: the call itself, the person's setting `pointer.pace`, the default of the way
// the pointer travels. The ways differ because the person watches them differently: the side browser is a shared view
// (the person follows what the agent does, so the recorded speed), computer use drives the real PC many times per task
// (a click per second at the recorded speed feels slow, so a little faster).
// Owns: the defaults and the resolution order. Never: timers, input, settings storage or I/O.

export type PointerWay = 'side-browser' | 'agent-browser' | 'computer' | 'tour';

export const PACE_MIN = 0.25;
export const PACE_MAX = 4;

/** Default pace per way. A click approach at 300 px to a 24 px target takes ~1230 ms at 1.0 and ~860 ms at 0.7. */
export const DEFAULT_PACE: Readonly<Record<PointerWay, number>> = {
  'side-browser': 1,
  'agent-browser': 1,
  computer: 0.7,
  tour: 1,
};

const usable = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value) && value > 0;
export const clampPace = (value: number): number => Math.min(PACE_MAX, Math.max(PACE_MIN, value));

/** The pace for one move: the call's, else the person's setting, else the way's default (never NaN, always 0.25–4). */
export function resolvePace(way: PointerWay, call?: unknown, setting?: unknown): number {
  if (usable(call)) return clampPace(call);
  if (usable(setting)) return clampPace(setting);
  return DEFAULT_PACE[way];
}
