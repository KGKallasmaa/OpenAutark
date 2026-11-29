// The chat's outbox on this device (Mika 29.11.2026, S9 0.3.23, task_9nehrs6z – "like WhatsApp"): a line that waits for
// the PC (pending-sends.ts holdPending) is kept here too, so it survives the app being closed or the page reloading, and
// comes back with its clock at the next start (pending-sends.ts restoreHeld) to go by itself (composer/send.ts flushHeld).
// It is kept as 'chat-out:<clientId>' in this page's IndexedDB (pwa/idb.ts's store; the page belongs to its PC, so it
// is that PC's outbox) – memory only where IndexedDB is missing or blocked. A line whose text holds a pasted key is never
// written here (pwa/idb.ts keeps no secrets); it waits in memory only. A line older than HELD_MAX_AGE_MS goes.
// Every storage call is caught: storage trouble keeps nothing here, it never fails a send.
// Owns: the kept lines. Never: sends, decides what waits, or keeps a line after it was sent or failed for good.

import type { ParamsOf } from '../../shared/api/methods.ts';
import { findKeys } from '../../shared/secrets/token-patterns.ts';
import type { KeyValue } from '../lib/take-store.ts';
import { idbDelete, idbGet, idbSet, idbSweep } from '../pwa/idb.ts';

/** One line waiting for its PC: what the chat shows and the request that goes again with the same clientId. */
export interface HeldLine {
  clientId: string;
  conversationId: string;
  body: string;
  createdAt: number;
  params: ParamsOf<'messages.send'>;
  /** The PC it was sent to (the clientId deduplicates only there). */
  deviceId?: string;
  remote: boolean;
}

const PREFIX = 'chat-out:';
/** A line that could not go for a week is no longer kept. */
export const HELD_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000;

const pageStorage: KeyValue = {
  get: (key) => idbGet(key),
  set: (key, value) => idbSet(key, value),
  remove: (key) => idbDelete(key),
  values: async (prefix) => {
    const out: unknown[] = [];
    await idbSweep(prefix, (value) => { out.push(value); return false; }); // a read: nothing is deleted
    return out;
  },
};

let kv: KeyValue | null = typeof indexedDB === 'undefined' ? null : pageStorage;
let queue: Promise<unknown> = Promise.resolve();
const kept = new Set<string>(); // written in this page life: only those are deleted again (no write per ordinary send)

/** The storage underneath (tests: a map; null: memory only). */
export function useOutboxStorage(next: KeyValue | null): void { kv = next; }

/** Storage calls one after another; trouble keeps nothing and never throws. */
function serial<T>(task: () => Promise<T> | undefined): Promise<T | undefined> {
  const run = queue.then(task, task).then((value) => value, () => undefined);
  queue = run;
  return run;
}

/** Keeps a waiting line (not one with a key in its text). */
export function keepLine(line: HeldLine): Promise<void> {
  if (!kv || kept.has(line.clientId) || findKeys(line.body).length) return Promise.resolve();
  kept.add(line.clientId);
  return serial(() => kv?.set(PREFIX + line.clientId, structuredClone(line))).then(() => undefined);
}

/** The line was sent or failed for good: it is kept no more. */
export function dropLine(clientId: string): Promise<void> {
  if (!kv || !kept.delete(clientId)) return Promise.resolve();
  return serial(() => kv?.remove(PREFIX + clientId)).then(() => undefined);
}

function valid(value: unknown): value is HeldLine {
  const line = value as Partial<HeldLine> | null;
  return !!line && typeof line.clientId === 'string' && typeof line.conversationId === 'string' && typeof line.body === 'string'
    && typeof line.createdAt === 'number' && !!line.params && line.params.clientId === line.clientId;
}

/** The kept lines, oldest first; those older than HELD_MAX_AGE_MS (or unreadable) are deleted. */
export async function keptLines(now: number = Date.now()): Promise<HeldLine[]> {
  const stored = await serial(() => kv?.values(PREFIX)) ?? [];
  const live: HeldLine[] = [];
  for (const value of stored) {
    if (valid(value) && now - value.createdAt <= HELD_MAX_AGE_MS) { kept.add(value.clientId); live.push(value); continue; }
    const id = (value as { clientId?: unknown } | null)?.clientId;
    if (typeof id === 'string') { kept.add(id); await dropLine(id); }
  }
  return live.sort((a, b) => a.createdAt - b.createdAt);
}
