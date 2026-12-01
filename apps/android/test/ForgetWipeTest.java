// Owns: host checks of "Forget this phone" (task_7h78g0xj, 30.11./1.12.2026) read from the sources: the confirm says that
// unsent messages and drafts go and what happens on the PC; the PC takes this phone's token back first (phone.forget over
// the phone-use socket, off the main thread, at most FORGET_PC_MS – a PC that is not reached never holds Forget up); then the
// page empties its own origin's storage (WebStorage.deleteOrigin leaves localStorage) and Forget waits for its end (bounded);
// only for the company that was current when the person confirmed; the bubble's draft, captures and notices go with it.
// Never: claims what a WebView on a phone really deleted or what a PC refused – that is the emulator check in
// workspace/task_7h78g0xj/ERGEBNIS.md.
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
        String link = source("CompanyLink.java");
        String capture = source("CaptureFiles.java");
        String use = source("phoneuse/UseLink.java");
        String todo = source("phoneuse/TodoButton.java");
        String service = source("phoneuse/UseService.java");

        // The confirm and what it says.
        String confirm = between(main, "public void confirmForget()", "static final String FORGET_TEXT");
        check(confirm.contains("FORGET_TEXT") && confirm.contains("forgetConfirmed()"), "the confirm shows FORGET_TEXT and starts forgetConfirmed");
        String text = between(main, "static final String FORGET_TEXT", ";\n");
        check(text.contains("not sent yet") && text.contains("drafts") && text.contains("bubble"), "the confirm says unsent messages and drafts (the bubble's too) go");
        check(text.contains("reachable") && text.contains("Settings › Devices"), "the confirm says a reachable PC signs the phone out, else where to remove it");
        check(between(main, "static final String FORGET_NOT_ON_PC", ";\n").contains("Settings › Devices"), "an unconfirmed Forget on the PC says where to remove the phone");

        // Step one: the PC takes the token back – bounded, off the main thread, only the current company's own link.
        check(main.contains("static final long FORGET_PC_MS = 3_000;"), "the PC gets at most 3 s");
        String start = between(main, "private void forgetConfirmed()", "private void forgetLocally(");
        check(start.contains("forgetting != null) return") && start.contains("forgetting = company"), "a second Forget while one runs does nothing");
        check(start.contains("company.equals(link.company)"), "the revoke goes over the forgotten company's own link only");
        check(start.contains("if (leaving == null) { forgetLocally(company, false); return; }"), "no link: local Forget at once");
        check(start.indexOf("forgetOnPc(FORGET_PC_MS") > 0 && start.indexOf("forgetLocally(company, revoked)") > start.indexOf("forgetOnPc("), "the local Forget follows the PC's answer");
        check(start.contains("on((shown) -> shown.forgetLocally("), "the answer comes back to the activity on screen (main thread)");
        check(main.contains("if (forgetting != null) return; // a running Forget"), "no company switch while Forget runs (its link stays up)");

        String asker = between(link, "void forgetOnPc(", "void refused()");
        check(asker.contains("new Thread(") && asker.contains("use.forgetHere(ms)"), "the PC is asked on a thread of its own");
        check(asker.contains("boolean revoked = false;") && asker.contains("done.accept(revoked)"), "any failure answers false, and done always hears once");

        String here = between(use, "public boolean forgetHere(", "static final String FORGET_METHOD");
        check(here.contains("request(FORGET_METHOD, Json.map(), ms)"), "phone.forget without params (a device names nobody else), bounded by ms");
        check(here.contains("Boolean.TRUE.equals(((Map<?, ?>) answer).get(\"ok\"))") && here.contains("catch (Refused refused)") && here.contains("return false"), "only {ok: true} counts; refused or late is false");
        check(use.contains("static final String FORGET_METHOD = \"phone.forget\";"), "the PC's method is phone.forget");

        // Step two: the page wipes its own origin; Forget waits for its end, bounded.
        String local = between(main, "private void forgetLocally(", "private void forgetCurrent()");
        check(local.contains("PhoneWeb.wipePage(web, origin,") && local.indexOf("forgetCurrent()") > local.indexOf("PhoneWeb.wipePage("), "the page wipes its origin before the pairing goes");
        check(local.contains("!company.equals(companies.currentId())") && local.contains("forgetting = null"), "only the company that was current when the person confirmed is forgotten");
        check(local.contains("if (!revoked) Toast.makeText(this, FORGET_NOT_ON_PC"), "an unconfirmed revoke is said");

        String script = between(web, "static final String WIPE_PAGE", "static final String WIPE_DONE");
        check(script.contains("localStorage.clear()") && script.contains("sessionStorage.clear()"), "the page clears its localStorage and sessionStorage");
        check(script.contains("Storage.prototype.setItem=function(){}"), "and writes nothing more there (pagehide flush)");
        check(script.contains("deleteDatabase") && script.contains("'workforce-pwa'") && script.contains("'autark-hosted'") && script.contains("f.databases()"), "the page deletes its IndexedDB databases, the known ones and every listed one");
        check(script.contains("r.onsuccess=r.onerror=r.onblocked="), "a blocked or failed deletion still settles (the wait never hangs on it)");
        check(script.contains("IDBFactory.prototype.open="), "and opens none again");
        check(script.contains("caches.delete") && script.contains("unregister()"), "Cache Storage and service workers go");
        check(script.contains("w.__autarkWipe=false") && script.contains("Promise.all(jobs).then(function(){w.__autarkWipe=true;})"), "the page marks the end of its asynchronous wipe");
        String wipe = between(web, "static void wipePage(", "static void forgetOrigin(");
        check(wipe.contains("url.startsWith(origin + \"/\")"), "the script runs only in the forgotten company's own origin");
        check(wipe.contains("WIPE_DONE") && wipe.contains("\"true\".equals(finished)") && wipe.contains("WIPE_POLL_MS"), "Forget waits for the page's end mark");
        check(wipe.contains("web.postDelayed(once, WIPE_WAIT_MS)") && wipe.contains("ran = true"), "Forget goes on after WIPE_WAIT_MS at the latest, once");
        check(web.contains("static final long WIPE_WAIT_MS = 2_000;"), "the page gets at most 2 s");

        // Step three: the pairing and what the phone kept for the company.
        String forget = between(main, "private void forgetCurrent()", "private void leaveWeb()");
        check(forget.contains("isDestroyed()"), "a late answer on a gone screen does nothing");
        check(forget.contains("PhoneWeb.forgetOrigin(web, gone)") && forget.indexOf("leaveWeb()") < forget.indexOf("PhoneWeb.forgetOrigin("), "the origin's IndexedDB and gate cookie still go natively, after the page left");
        check(forget.contains("UseService.forgetDraft()"), "the bubble's draft goes with the company");
        check(forget.contains("CaptureFiles.clear(this)") && between(capture, "static void clear(", "private static File dir(").contains("file.delete()"), "captures not uploaded yet go");
        check(forget.contains("AppNotices.clear(this)"), "its notices go");
        check(forget.contains("companies.remove(companies.currentId())"), "the pairing (token, seed, relay) goes from the prefs");

        String all = main + web + todo + service + link + use;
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
