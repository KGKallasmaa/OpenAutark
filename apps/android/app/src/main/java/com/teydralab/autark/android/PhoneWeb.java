// Owns: the app's WebView as MainActivity uses it – its settings (JavaScript and DOM storage on, no file access, content://
// for the document picker, no mixed content, media without a second tap for a call's voice – B-084 decision 5, the
// AutarkAndroid/<version> (Android <release>; <maker> <model>) user agent, first-party cookies only), pictures the keyboard hands over (KeyboardContent), its navigation (PhoneNavigation), downloads of the PC's
// /files/ links to the phone (PhoneDownloads), and wiping one company's origin when the phone forgets it (its web storage
// and gate cookie; other companies' origins stay). Never: a JavaScript interface, debugging in release, or another origin's data.
package com.teydralab.autark.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Build;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.Toast;
import com.teydralab.autark.android.relay.StreamProxy;
import java.util.function.Supplier;

final class PhoneWeb {
    private PhoneWeb() {}

    @SuppressLint("SetJavaScriptEnabled")
    static WebView create(Activity activity, Supplier<String> origin, PhoneNavigation.Host host, KeyboardContent.Sink pictures) {
        WebView web = KeyboardContent.webView(activity, pictures); // a picture from the keyboard's clipboard row lands (FCMWSZNH)
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true); // Android document picker supplies content:// URIs.
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false); // a call's voice plays without a second tap
        settings.setUserAgentString(settings.getUserAgentString() + " AutarkAndroid/" + UpdateCheck.installedName(activity) + device());
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        WebView.setWebContentsDebuggingEnabled(false);
        web.setWebViewClient(new PhoneNavigation(host));
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (!PhoneDownloads.fetch(activity, origin.get(), url, disposition, mime, (name) -> {}))
                Toast.makeText(activity, "This file opens on the PC; Save in the app puts it on the phone.", Toast.LENGTH_LONG).show();
        });
        return web;
    }

    /** " (Android 16; samsung SM-S918B)": Chrome's reduced user agent hides the model, a feedback report names it
     *  (ui/feedback/client.ts on the PC reads it). Brackets and semicolons in a maker's name would break the group. */
    static String device() {
        String model = (Build.MANUFACTURER + " " + Build.MODEL).replaceAll("[();]", " ").replaceAll("\\s+", " ").trim();
        String release = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE.replaceAll("[();\\s]", "");
        return " (Android " + release + (model.isEmpty() ? "" : "; " + model) + ")";
    }

    /** Lets only this WebView through the company's local entrance (the gate cookie on its origin). */
    static void admit(String origin, String gate) {
        CookieManager cookies = CookieManager.getInstance();
        cookies.setCookie(origin, StreamProxy.GATE_COOKIE + "=" + gate + "; Path=/; HttpOnly; SameSite=Strict");
        cookies.flush();
    }

    /** How long Forget waits for the page's own wipe before it goes on anyway (the native step after it deletes IndexedDB too). */
    static final long WIPE_WAIT_MS = 2_000;
    /** How often Forget asks the page whether its wipe finished. */
    static final long WIPE_POLL_MS = 100;

    /**
     * task_7h78g0xj (30.11.2026): WebStorage.deleteOrigin empties only the origin's IndexedDB and file systems (Chromium's
     * AwQuotaManagerBridge::DeleteOriginFramework), not its localStorage – the company's token, drafts, chat state – nor its
     * Cache Storage or service worker, and Android offers no other call for one origin. So the page empties its own origin
     * and then writes nothing more (a pagehide flush must not put a copy back). Only this origin: the script runs in it.
     * localStorage and sessionStorage go at once; the asynchronous rest (IndexedDB, Cache Storage, service worker) sets
     * window.__autarkWipe = true when all of it settled (WIPE_DONE). A database the page still holds open answers
     * 'blocked' – it counts as settled, its deletion runs on when the page goes (leaveWeb), and deleteOrigin after it.
     */
    static final String WIPE_PAGE = "(function(){var w=window,n=0,jobs=[];w.__autarkWipe=false;"
            + "function settle(p){jobs.push(Promise.resolve(p).then(function(){},function(){}));}"
            + "try{n=localStorage.length;localStorage.clear();}catch(e){}"
            + "try{sessionStorage.clear();}catch(e){}"
            + "try{Storage.prototype.setItem=function(){};}catch(e){}"
            + "try{var f=indexedDB;"
            + "var del=function(d){return new Promise(function(ok){var r=f.deleteDatabase(d);r.onsuccess=r.onerror=r.onblocked=function(){ok();};});};"
            + "settle(Promise.all(['workforce-pwa','autark-hosted'].map(del)));"
            + "if(f.databases)settle(f.databases().then(function(l){return Promise.all(l.map(function(d){return d.name?del(d.name):0;}));}));"
            + "IDBFactory.prototype.open=function(){throw new DOMException('This company was forgotten.','InvalidStateError');};}catch(e){}"
            + "try{settle(caches.keys().then(function(k){return Promise.all(k.map(function(c){return caches.delete(c);}));}));}catch(e){}"
            + "try{settle(navigator.serviceWorker.getRegistrations().then(function(r){return Promise.all(r.map(function(x){return x.unregister();}));}));}catch(e){}"
            + "Promise.all(jobs).then(function(){w.__autarkWipe=true;});"
            + "return n;})()";

    /** "true" once WIPE_PAGE's asynchronous part settled. */
    static final String WIPE_DONE = "window.__autarkWipe===true";

    /** Forget, step one: the page on `origin` empties its own storage (WIPE_PAGE); `done` runs once on the main thread when
     *  the page says it finished (WIPE_DONE), after WIPE_WAIT_MS at the latest, or at once when no page of `origin` is
     *  loaded (forgetOrigin still deletes its IndexedDB). */
    static void wipePage(WebView web, String origin, Runnable done) {
        Runnable once = new Runnable() {
            private boolean ran;
            @Override public void run() { if (ran) return; ran = true; done.run(); }
        };
        String url = web.getUrl();
        if (origin == null || url == null || !url.startsWith(origin + "/")) { once.run(); return; }
        long until = android.os.SystemClock.uptimeMillis() + WIPE_WAIT_MS;
        Runnable[] ask = new Runnable[1];
        ask[0] = () -> web.evaluateJavascript(WIPE_DONE, (finished) -> {
            if ("true".equals(finished)) once.run();
            else if (android.os.SystemClock.uptimeMillis() < until) web.postDelayed(ask[0], WIPE_POLL_MS);
        });
        web.evaluateJavascript(WIPE_PAGE, (cleared) -> ask[0].run());
        web.postDelayed(once, WIPE_WAIT_MS);
    }

    /** "Forget this phone" for one company: its origin's web storage and gate cookie go, and the WebView's cache and history. */
    static void forgetOrigin(WebView web, String origin) {
        web.clearCache(true);
        web.clearHistory();
        if (origin == null) return;
        WebStorage.getInstance().deleteOrigin(origin);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setCookie(origin, StreamProxy.GATE_COOKIE + "=; Max-Age=0; Path=/");
        cookies.flush();
    }
}
