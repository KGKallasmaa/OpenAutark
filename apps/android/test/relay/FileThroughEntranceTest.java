// Owns: FileFetch through the app's real local entrance (StreamProxy) to a stand-in PC whose channel dies in the middle
// of the answer: the next try runs on a new channel, its Range reaches the PC and the 206 comes back, and the file is
// whole. Uses RtcStandIns' pinned handshake over an in-memory pipe.
// Never: a relay, a phone or the PC's runtime.
package com.teydralab.autark.android.relay;

import com.teydralab.autark.android.FileFetch;
import com.teydralab.autark.android.FileFetchTest;
import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

public final class FileThroughEntranceTest {
    private static final byte[] BODY = new byte[150_000];
    private static final int CUT = 80_000;
    private static int assertions;
    private static volatile PeerChannel current;
    private static volatile StreamProxy proxy;
    private static volatile Throwable failed;

    public static void main(String[] args) throws Exception {
        new Random(11).nextBytes(BODY);
        List<String> heads = new CopyOnWriteArrayList<>();
        List<String> log = new CopyOnWriteArrayList<>();
        proxy = new StreamProxy(0, "g4te", new StreamProxy.Channels() {
            @Override public PeerChannel await(long timeoutMs) { return current; }
            @Override public PeerChannel used() { return current; }
            @Override public void probe() {}
        }, new UiFiles(path -> null));
        File folder = Files.createTempDirectory("entrance").toFile();
        try {
            String sha = FileFetchTest.sha(BODY);
            FileFetchTest.Time time = new FileFetchTest.Time();
            FileFetchTest.Got got = new FileFetchTest.Got();
            FileFetch fetch = new FileFetch(25L * 1024 * 1024, time, time);
            fetch.start(new URL(proxy.origin() + "/files/" + sha + "?token=t0k"), sha, () -> StreamProxy.GATE_COOKIE + "=g4te", folder, log::add, got);
            channel(heads, CUT);
            check(time.next() && got.ends == 0, "the channel died mid-answer: not done");
            File[] parts = folder.listFiles();
            check(parts.length == 1 && parts[0].length() == CUT, "what came through the entrance is kept (" + (parts.length == 1 ? parts[0].length() : -1) + " bytes, " + log + ")");
            channel(heads, BODY.length);
            check(time.next(), "the next try");
            if (failed != null) throw new AssertionError(failed);
            check(heads.size() == 2 && heads.get(1).contains("\r\nRange: bytes=" + CUT + "-\r\n"), "the Range reaches the PC through the entrance");
            check(got.ends == 1 && Arrays.equals(got.bytes, BODY), "the 206 comes back and the file is whole (" + log + ")");
        } finally {
            proxy.close();
            for (File file : folder.listFiles()) Files.delete(file.toPath());
            Files.delete(folder.toPath());
        }
        System.out.println(assertions + " file-through-entrance assertions passed.");
    }

    /** A new current channel whose PC answers one request, sending the file up to `until`; short of its end, it then dies. */
    private static void channel(List<String> heads, int until) throws Exception {
        RtcStandIns.Mem phone = new RtcStandIns.Mem(false), pcSide = new RtcStandIns.Mem(false);
        phone.peer = pcSide;
        pcSide.peer = phone;
        RtcStandIns.FakePc pc = new RtcStandIns.FakePc(pcSide, RtcStandIns.PC_SEED, Crypto.ed25519Public(RtcStandIns.PHONE_SEED));
        PeerChannel[] made = new PeerChannel[1];
        made[0] = PeerChannel.connect(phone, RtcStandIns.PHONE_SEED, "dev_phone", RtcStandIns.PC_PUB, new PeerChannel.Listener() {
            @Override public void message(Map<String, Object> message) { proxy.deliver(made[0], message); }
            @Override public void closed() { proxy.channelClosed(made[0]); }
        });
        current = made[0];
        Thread serve = new Thread(() -> {
            try { answer(pc, heads, until); } catch (Throwable error) { failed = error; pcSide.close(); }
        }, "entrance-test-pc");
        serve.setDaemon(true);
        serve.start();
    }

    private static void answer(RtcStandIns.FakePc pc, List<String> heads, int until) throws Exception {
        StringBuilder head = new StringBuilder();
        long stream = -1;
        while (head.indexOf("\r\n\r\n") < 0) {
            Map<String, Object> m = message(pc);
            if ("o".equals(m.get("t"))) stream = Json.num(m, "s", -1);
            if ("d".equals(m.get("t"))) head.append(new String(Base64.getDecoder().decode(Json.str(m, "b")), StandardCharsets.ISO_8859_1));
        }
        heads.add(head.toString());
        int at = head.indexOf("Range: bytes=");
        int from = at < 0 ? 0 : Integer.parseInt(head.substring(at + 13, head.indexOf("-", at + 13)));
        String status = from == 0 ? "200 OK\r\n" : "206 Partial Content\r\nContent-Range: bytes " + from + "-" + (BODY.length - 1) + "/" + BODY.length + "\r\n";
        byte[] top = ("HTTP/1.1 " + status + "Content-Length: " + (BODY.length - from) + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        long sent = send(pc, stream, top);
        for (int i = from; i < until; i += 20_000) sent += send(pc, stream, Arrays.copyOfRange(BODY, i, Math.min(until, i + 20_000)));
        if (until == BODY.length) { pc.send(Json.map("t", "e", "s", stream)); return; }
        for (long acked = 0; acked < sent; ) { // the entrance wrote it all to the app's socket: now the channel dies
            Map<String, Object> m = message(pc);
            if ("a".equals(m.get("t"))) acked += Json.num(m, "n", 0);
        }
        pc.pipe.close();
    }

    private static long send(RtcStandIns.FakePc pc, long stream, byte[] data) throws Exception {
        pc.send(Json.map("t", "d", "s", stream, "b", Base64.getEncoder().encodeToString(data)));
        return data.length;
    }

    private static Map<String, Object> message(RtcStandIns.FakePc pc) throws Exception {
        Map<String, Object> m = pc.inbox.poll(5, TimeUnit.SECONDS);
        if (m == null) throw new AssertionError("nothing from the phone");
        return m;
    }

    private static void check(boolean condition, String what) {
        assertions++;
        if (!condition) throw new AssertionError(what);
    }
}
