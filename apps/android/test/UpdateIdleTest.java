package com.teydralab.autark.android;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UpdateIdleTest {
    private static int assertions;

    public static void main(String[] args) throws InterruptedException {
        UpdateIdle idle = new UpdateIdle();
        check(!UpdateIdle.quiet(-1, 50_000), "foreground or unknown");
        check(!UpdateIdle.quiet(1_000, 5_999), "brief switch is not quiet");
        check(UpdateIdle.quiet(1_000, 6_000), "five seconds stopped");
        check(!idle.allow(1, 5, true, true), "no unsolicited readiness");
        idle.ask(1, 6_000);
        check(!idle.allow(1, 6_001, false, true), "unready page (e.g. draft, dictation or recording)");
        idle.ask(2, 11_000);
        check(!idle.allow(2, 11_001, true, false), "native activity began during the check");
        idle.ask(3, 16_000);
        check(!idle.allow(3, 17_001, true, true), "stale reply");
        idle.ask(4, 21_000);
        check(!idle.allow(3, 21_001, true, true), "reply to a prior attempt");
        check(idle.allow(4, 21_001, true, true), "later quiet retry");
        check(!idle.allow(4, 21_002, true, true), "no reuse of the reply");
        checkPhoneRace();
        System.out.println("UpdateIdleTest: " + assertions + " assertions passed");
    }

    private static void checkPhoneRace() throws InterruptedException {
        CountDownLatch began = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicBoolean acquired = new AtomicBoolean();
        Thread step = new Thread(() -> {
            acquired.set(UpdatePhoneGate.beginStep());
            began.countDown();
            try { finish.await(); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            finally { if (acquired.get()) UpdatePhoneGate.endStep(); }
        });
        step.start();
        try {
            began.await();
            check(acquired.get(), "agent starts after download");
            check(!UpdatePhoneGate.beginInstall(), "a late phone worker blocks the hand-off");
        } finally { finish.countDown(); step.join(); }
        check(UpdatePhoneGate.beginInstall(), "handoff after worker exits");
        try {
            check(!UpdatePhoneGate.beginStep(), "a worker cannot begin while Android owns the silent install");
            check(!UpdatePhoneGate.beginInstall(), "one handoff");
        } finally { UpdatePhoneGate.finishInstall(); }
        check(UpdatePhoneGate.beginStep(), "phone available again after dialog or failure");
        UpdatePhoneGate.endStep();
    }

    private static void check(boolean ok, String what) {
        assertions++;
        if (!ok) throw new AssertionError(what);
    }
}
