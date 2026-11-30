// Owns: host checks that a bubble dictation take is never lost when nobody hears it (feedback FCMWUW6A, 30.11.2026:
// "wenn das nicht transkribiert, weil gerade kein PC connected ist, dann ist einfach die Aufnahme weg"): KeptAudio
// writes the unheard pieces into one 16 kHz mono WAV file that grows piece by piece, an empty take leaves no file, a
// dropped one deletes it; and, read from the sources (the rest needs Android), Dictation keeps every piece it could not
// hear and hands the file on, the bubble attaches it to the draft as an audio recording.
// Never: a device test (the microphone, the PC and the draft are checked on a phone).
package com.teydralab.autark.android.phoneuse;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

public final class KeptAudioTest {
    private static int assertions;

    private static void check(boolean ok, String what) {
        assertions++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        file();
        empty();
        dropped();
        wiring();
        System.out.println("KeptAudioTest: " + assertions + " assertions passed");
    }

    private static void file() throws Exception {
        File at = File.createTempFile("kept", ".wav");
        KeptAudio kept = new KeptAudio(at);
        kept.add(new short[] { 9, 1, -1, 9 }, 1, 3);
        kept.add(new short[] { 300 }, 0, 1);
        check(kept.ms() == 0 && kept.samples() == 3, "three samples kept");
        File done = kept.close();
        check(done != null && done.equals(at), "the take's file");
        byte[] wav = Files.readAllBytes(at.toPath());
        check(wav.length == 44 + 6, "header plus three samples");
        check(new String(Arrays.copyOfRange(wav, 0, 4), StandardCharsets.US_ASCII).equals("RIFF")
                && new String(Arrays.copyOfRange(wav, 8, 12), StandardCharsets.US_ASCII).equals("WAVE"), "a RIFF WAVE file");
        check(le32(wav, 4) == 36 + 6 && le32(wav, 40) == 6, "file and data lengths patched at close");
        check(le32(wav, 24) == SpokenAudio.RATE && le16(wav, 22) == 1 && le16(wav, 34) == 16, "16 kHz, mono, 16 bit");
        check((short) le16(wav, 44) == 1 && (short) le16(wav, 46) == -1 && (short) le16(wav, 48) == 300, "the samples in order");
        check(kept.close() == null, "closed once");
        at.delete();
    }

    private static void empty() throws Exception {
        File at = File.createTempFile("kept", ".wav");
        KeptAudio kept = new KeptAudio(at);
        check(kept.close() == null && !at.exists(), "nothing kept: no file");
    }

    private static void dropped() throws Exception {
        File at = File.createTempFile("kept", ".wav");
        KeptAudio kept = new KeptAudio(at);
        kept.add(new short[SpokenAudio.RATE], 0, SpokenAudio.RATE);
        check(kept.ms() == 1_000, "one second kept");
        kept.drop();
        check(!at.exists() && kept.close() == null, "a dropped take leaves nothing");
    }

    private static void wiring() throws Exception {
        String dictation = source("Dictation.java");
        check(dictation.contains("interface Done { void heard(String text, String problem, File audio); }"), "the take's end carries the unheard audio");
        check(dictation.contains("keep(pcm, voiced);"), "a piece nobody heard is kept");
        check(dictation.indexOf("keep(pcm, voiced);") < dictation.indexOf("if (link == null)"), "kept before the unlinked return");
        check(dictation.contains("kept.drop()"), "cancel drops the kept audio");
        String button = source("TodoButton.java");
        check(button.contains("keepUnheard(audio)"), "the panel's take attaches the unheard audio");
        check(button.contains("holdAudio = audio;") && button.contains("keepUnheard(audio)"), "the hold's take does too");
        check(button.contains("\"audio/wav\""), "attached as a WAV recording");
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(Paths.get(System.getProperty("autark.android"),
                "app/src/main/java/com/teydralab/autark/android/phoneuse", name)), StandardCharsets.UTF_8);
    }

    private static int le16(byte[] b, int at) { return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8; }

    private static int le32(byte[] b, int at) { return le16(b, at) | le16(b, at + 2) << 16; }
}
