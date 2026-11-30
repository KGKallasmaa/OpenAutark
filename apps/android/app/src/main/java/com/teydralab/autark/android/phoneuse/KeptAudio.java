// Owns: the part of a bubble dictation take nobody heard (feedback FCMWUW6A, 30.11.2026: "wenn das nicht transkribiert,
// weil gerade kein PC connected ist, dann ist einfach die Aufnahme weg") – Dictation hands it every voiced piece that no
// recognizer turned into text, and it writes them in order into one 16 kHz mono PCM16 WAV file (the header's lengths
// patched at close), so the take lands in the draft as an audio recording instead of being gone. Pure Java, so a host
// test pins it (test/phoneuse/KeptAudioTest.java).
// Never: Android classes, keeps a file for an empty or dropped take, or decides what was said.
package com.teydralab.autark.android.phoneuse;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

final class KeptAudio {
    private final File file;
    private RandomAccessFile out;
    private long samples;
    private boolean ended;

    /** Keeps into `file` (created by the caller; it is overwritten). */
    KeptAudio(File file) { this.file = file; }

    /** Appends pcm[from, to); false when the file could not be written (what was kept stays). */
    synchronized boolean add(short[] pcm, int from, int to) {
        if (ended || to <= from) return !ended;
        try {
            if (out == null) {
                out = new RandomAccessFile(file, "rw");
                out.setLength(0);
                out.write(new byte[44]); // the header, written at close
            }
            byte[] bytes = new byte[(to - from) * 2];
            for (int i = from, at = 0; i < to; i++, at += 2) { bytes[at] = (byte) pcm[i]; bytes[at + 1] = (byte) (pcm[i] >> 8); }
            out.write(bytes);
            samples += to - from;
            return true;
        } catch (IOException full) {
            return false;
        }
    }

    synchronized long samples() { return samples; }

    synchronized long ms() { return samples * 1000 / SpokenAudio.RATE; }

    /** Ends it: the WAV file, or null when nothing was kept (no file is left then) or it ended already. */
    synchronized File close() {
        if (ended) return null;
        ended = true;
        try {
            if (out == null || samples == 0) { closeQuietly(); file.delete(); return null; }
            out.seek(0);
            byte[] header = SpokenAudio.wav(new short[0], 0, 0);
            long bytes = samples * 2;
            put32(header, 4, 36 + bytes);
            put32(header, 40, bytes);
            out.write(header);
            out.close();
            out = null;
            return file;
        } catch (IOException failed) {
            closeQuietly();
            file.delete();
            return null;
        }
    }

    /** Drops it: nothing is kept. */
    synchronized void drop() {
        ended = true;
        closeQuietly();
        file.delete();
    }

    private void closeQuietly() {
        if (out != null) { try { out.close(); } catch (IOException ignored) { /* gone anyway */ } }
        out = null;
    }

    private static void put32(byte[] b, int at, long value) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) (value >> (8 * i));
    }
}
