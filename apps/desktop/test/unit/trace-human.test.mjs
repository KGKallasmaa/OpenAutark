// A stroke along a route in the recorded hand's style: ends on the route, whole growing ms, deterministic, pace scales the time.
import test from 'node:test';
import assert from 'node:assert/strict';
import { planStroke } from '../src/shared/model/trace-human.ts';
import { seededRandom } from '../src/shared/model/pointer-motion.ts';

const circle = Array.from({ length: 61 }, (_, i) => ({ x: 300 + 120 * Math.cos((i / 60) * 2 * Math.PI), y: 300 + 120 * Math.sin((i / 60) * 2 * Math.PI) }));
const plan = (route, options = {}) => planStroke(route, options, seededRandom(options.seed ?? 1));

test('first step is near the start, the last exactly the route end; t whole and growing', () => {
  const steps = plan(circle, { seed: 4 });
  assert.deepEqual({ x: steps.at(-1).x, y: steps.at(-1).y }, circle.at(-1));
  assert.ok(steps.every((s, i) => Number.isFinite(s.x + s.y) && Number.isInteger(s.t) && s.t > (steps[i - 1]?.t ?? 0)));
  assert.ok(Math.hypot(steps[0].x - circle[0].x, steps[0].y - circle[0].y) < 20);
});

test('same seed same stroke; pace 0.5 takes about half the time; speed near the recorded ~100 px/s', () => {
  assert.deepEqual(plan(circle, { seed: 7 }), plan(circle, { seed: 7 }));
  const length = 2 * Math.PI * 120;
  const one = plan(circle, { seed: 7 }).at(-1).t, half = plan(circle, { seed: 7, pace: 0.5 }).at(-1).t;
  assert.ok(Math.abs(half / one - 0.5) < 0.05, `${half} vs ${one}`);
  const speed = (length / one) * 1000;
  assert.ok(speed > 60 && speed < 160, `${speed} px/s`);
});

test('stays near the route (sideways wander of a few px, never a zigzag) and never NaN on bad input', () => {
  const steps = plan(circle, { seed: 3 });
  for (const s of steps) {
    const radial = Math.abs(Math.hypot(s.x - 300, s.y - 300) - 120);
    assert.ok(radial < 14, `${radial.toFixed(1)} px off the line`);
  }
  assert.deepEqual(plan([{ x: 1, y: 1 }]), [{ x: 1, y: 1, t: 0 }]);
  assert.deepEqual(plan([]), []);
  assert.deepEqual(plan([{ x: 1, y: 1 }, { x: NaN, y: 3 }]), [{ x: 1, y: 1, t: 0 }]);
  assert.ok(plan(circle, { pace: NaN, stepMs: NaN, seed: 2 }).every((s) => Number.isFinite(s.x + s.y + s.t)));
});
