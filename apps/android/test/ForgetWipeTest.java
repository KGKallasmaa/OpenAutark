// Owns: host checks of "Forget this phone" (task_7h78g0xj, 30.11.2026) read from the sources: the confirm says that unsent
// messages and drafts go, the page empties its own origin's storage first (WebStorage.deleteOrigin leaves localStorage),
// only for the company that was current when the person confirmed, and the bubble's draft goes with it. Never: claims
// what a WebView on a phone really deleted – that is the emulator/device check in workspace/task_7h78g0xj/ERGEBNIS.md.
package com.teydralab.autark.android;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class ForgetWipeTest {
    private static int checks;

    public static void main(String[] args) throws IOException {
        String main = source("MainActivity.java");
        String web = source("PhoneWeb.java");
        String todo = source("phoneuse/TodoButton.java");
        String service = source("phoneuse/UseService.java");

        String confirm = between(main, "public void confirmForget()", "private void forgetCurrent()");
        check(confirm.contains("FORGET_TEXT"), "the confirm shows FORGET_TEXT");
        String text = between(main, "static final String FORGET_TEXT", ";\n");
        check(text.contains("not sent yet") && text.contains("drafts") && text.contains("bubble"), "the confirm says unsent messages and drafts (the bubble's too) go");
        check(confirm.indexOf("PhoneWeb.wipePage(") > 0 && confirm.indexOf("PhoneWeb.wipePage(") < confirm.indexOf("forgetCurrent()"), "the page wipes its origin before the pairing goes");
        check(confirm.contains("companies.currentId()") && confirm.contains(".equals(companies.currentId())"), "only the company that was current when the person confirmed is forgotten");

        String forget = between(main, "private void forgetCurrent()", "private void leaveWeb()");
        check(forget.contains("PhoneWeb.forgetOrigin(web, gone)"), "the origin's IndexedDB and gate cookie still go natively");
        check(forget.contains("UseService.forgetDraft()"), "the bubble's draft goes with the company");
        check(forget.contains("isDestroyed()"), "a late wipe answer on a gone screen does nothing");

        String script = between(web, "static final String WIPE_PAGE", "static void wipePage(");
        check(script.contains("localStorage.clear()"), "the page clears its localStorage");
        check(script.contains("Storage.prototype.setItem=function(){}"), "and writes nothing more there (pagehide flush)");
        check(script.contains("deleteDatabase") && script.contains("'workforce-pwa'") && script.contains("'autark-hosted'"), "the page deletes its IndexedDB databases");
        check(script.contains("IDBFactory.prototype.open="), "and opens none again");
        check(script.contains("caches.delete") && script.contains("unregister()"), "Cache Storage and service workers go");
        String wipe = between(web, "static void wipePage(", "static void forgetOrigin(");
        check(wipe.contains("url.startsWith(origin + \"/\")"), "the script runs only in the forgotten company's own origin");
        check(wipe.contains("WIPE_WAIT_MS") && wipe.contains("ran = true"), "Forget goes on after WIPE_WAIT_MS at the latest, once");

        String all = main + web + todo + service;
        check(!all.contains("deleteAllData") && !all.contains("deleteBrowsingData"), "no call that empties every company's origin (127.0.0.1 is one site)");

        String drop = between(todo, "void forgetDraft()", "private void draftSent()");
        check(drop.contains("stopAudio(false)") && drop.contains("dropDictation()") && drop.contains("dropHold()") && drop.contains("draftSent()"), "the bubble's draft, take and recording go unkept");
        check(between(service, "public static void forgetDraft()", "}\n").contains("button.forgetDraft()"), "UseService hands Forget to the bubble");

        System.out.println("ForgetWipeTest: " + checks + " checks passed");
    }

    private static String source(String name) throws IOException {
        Path root = Paths.get(System.getProperty("autark.android", "."), "app/src/main/java/com/teydralab/autark/android");
        return new String(Files.readAllBytes(root.resolve(name)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String between(String text, String from, String to) {
        int start = text.indexOf(from);
        if (start < 0) throw new AssertionError("missing: " + from);
        int end = text.indexOf(to, start + from.length());
        if (end < 0) throw new AssertionError("missing after " + from + ": " + to);
        return text.substring(start, end);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("check " + checks + " failed: " + what);
    }
}
