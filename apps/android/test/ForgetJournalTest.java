// Owns: host checks of ForgetJournal (task_7h78g0xj, 1.12.2026) – what "Forget this phone" still owes across a closed
// screen or an ended process: a Forget that began and did not end is found at the next start; an origin whose page
// storage was not proven empty stays listed until a wipe proves it; an origin a paired company still uses is never handed
// out (its data stays), nor the one a running Forget works on; what was not confirmed is said once.
// Never: claims what a WebView on a phone deleted – that is the emulator check in workspace/task_7h78g0xj.
package com.teydralab.autark.android;

import com.teydralab.autark.android.relay.PhoneConnection;
import com.teydralab.autark.android.relay.StreamProxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ForgetJournalTest {
    private static int checks;

    public static void main(String[] args) {
        String a = StreamProxy.originOf(47920), b = StreamProxy.originOf(47921);
        check(a.equals("http://127.0.0.1:47920"), "a company's origin is its entrance on 127.0.0.1:<port>");

        // A Forget that ends normally, confirmed and proven: nothing is left.
        Map<String, String> prefs = new HashMap<>();
        ForgetJournal journal = new ForgetJournal(store(prefs));
        journal.begin("c1", a);
        check("c1".equals(journal.leftover()) && a.equals(journal.leftoverOrigin()), "a begun Forget is found (a process that ends now finishes it at the next start)");
        check(journal.wipes().equals(Collections.singletonList(a)), "its origin is listed before anything is deleted");
        journal.ended("c1", a, true, true);
        check(journal.leftover() == null && journal.leftoverOrigin() == null, "an ended Forget is not found again");
        check(journal.wipes().isEmpty(), "a proven wipe leaves no origin listed");
        check(journal.takeNote() == null, "confirmed and proven: nothing to say");
        check(prefs.isEmpty(), "and nothing stays in the prefs");

        // The PC not reached, the page storage not proven: both are said, the origin stays for the next start.
        journal.begin("c2", b);
        journal.ended("c2", b, false, false);
        check(journal.leftover() == null, "the pairing went: no half-done Forget");
        check(journal.wipes().equals(Collections.singletonList(b)), "an unproven wipe keeps the origin listed");
        String note = journal.takeNote();
        check(note != null && note.contains(ForgetJournal.NOTE_PC) && note.contains(ForgetJournal.NOTE_WIPE), "the unconfirmed PC and the unproven wipe are said");
        check(journal.takeNote() == null, "said once");

        // A journal read anew (the next start) sees the same.
        ForgetJournal again = new ForgetJournal(store(prefs));
        check(again.wipes().equals(Collections.singletonList(b)), "the list outlives the process (it is in the prefs)");

        // The next start: never an origin a paired company uses, never the running Forget's.
        prefs.clear();
        journal.begin("c1", a);
        journal.ended("c1", a, true, false);
        journal.begin("c2", b);
        check(journal.due(Collections.<String>emptyList(), b).equals(Collections.singletonList(a)), "the running Forget's origin is left to it");
        check(journal.wipes().contains(b), "and stays listed for it");
        check(journal.due(Collections.singletonList(a), null).equals(Collections.singletonList(b)), "an origin a paired company uses is not handed out");
        check(!journal.wipes().contains(a), "and leaves the list unwiped (that company's data stays)");
        journal.wiped(b);
        check(journal.wipes().isEmpty(), "a wipe proven at the start clears the origin");
        journal.unproven();
        check(ForgetJournal.NOTE_WIPE.equals(journal.takeNote()), "a failed wipe at the start is said again");

        // Order of begin: the origin is listed before the company is marked (a process that ends between leaves no
        // company forgotten without its origin listed).
        List<String> order = new ArrayList<>();
        ForgetJournal watched = new ForgetJournal(new Companies.Store() {
            final Map<String, String> m = new HashMap<>();
            @Override public String get(String key) { return m.get(key); }
            @Override public void put(String key, String value) { order.add(key); if (value == null) m.remove(key); else m.put(key, value); }
        });
        watched.begin("c3", a);
        check(order.equals(Arrays.asList(ForgetJournal.WIPE, ForgetJournal.ORIGIN, ForgetJournal.COMPANY)), "begin writes the origin's listing first, the company last");
        watched.begin("c3", a);
        check(watched.wipes().size() == 1, "an origin is listed once");

        // An origin listed while its company was not removed yet (the process ended inside begin): the company stays paired,
        // so its origin is not wiped.
        Map<String, String> half = new HashMap<>();
        ForgetJournal partial = new ForgetJournal(store(half));
        half.put(ForgetJournal.WIPE, "[\"" + a + "\"]");
        check(partial.leftover() == null && partial.due(Collections.singletonList(a), null).isEmpty(), "a company still paired keeps its storage");

        // Companies hands the ports of the companies still paired (their origins are the live ones).
        Map<String, String> rows = new HashMap<>();
        Companies companies = new Companies(store(rows), store(new HashMap<>()));
        List<PhoneConnection.Pc> pcs1 = Collections.singletonList(new PhoneConnection.Pc(hex('1'), "pk1", "PC one", "d1"));
        List<PhoneConnection.Pc> pcs2 = Collections.singletonList(new PhoneConnection.Pc(hex('2'), "pk2", "PC two", "d2"));
        String first = companies.add(new PhoneConnection.Paired("wss://relay", "seed1", "dev1", "tok1", pcs1));
        String second = companies.add(new PhoneConnection.Paired("wss://relay", "seed2", "dev2", "tok2", pcs2));
        check(companies.portOf(first) == Companies.FIRST_PORT && companies.portOf(second) == Companies.FIRST_PORT + 1, "each company's own port");
        check(companies.portOf("nope") == -1, "no port for a company not paired");
        check(companies.ports().equals(Arrays.asList(Companies.FIRST_PORT, Companies.FIRST_PORT + 1)), "the ports of every paired company");
        companies.remove(first);
        check(companies.ports().equals(Collections.singletonList(Companies.FIRST_PORT + 1)), "a forgotten company's port is no longer live");

        System.out.println("ForgetJournalTest: " + checks + " checks passed");
    }

    private static String hex(char c) { char[] out = new char[64]; Arrays.fill(out, c); return new String(out); }

    private static Companies.Store store(Map<String, String> map) {
        return new Companies.Store() {
            @Override public String get(String key) { return map.get(key); }
            @Override public void put(String key, String value) { if (value == null) map.remove(key); else map.put(key, value); }
        };
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("check " + checks + " failed: " + what);
    }
}
