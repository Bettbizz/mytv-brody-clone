package app.bizflix.tv.sniff

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.bizflix.tv.sources.StreamUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Hidden WebView that runs an embed page's own player and reports the HLS/MP4 URL it loads.
 *
 * Three detection layers (same idea as Brody's TV):
 *  1. `shouldInterceptRequest` sees every network request the page makes.
 *  2. Injected JS hooks Hls.js, jwplayer, fetch/XHR and <video> elements.
 *  3. Auto-click of play buttons so pages that wait for a tap still start.
 */
class SnifferWebView(private val context: Context) {

    private var webView: WebView? = null
    private var onFoundCallback: ((StreamUrl) -> Unit)? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private var landingHost: String? = null
    /** Current page URL cached on the UI thread; WebView.url must never be read off-thread. */
    @Volatile private var pageUrl: String? = null
    /** Lean mode: let the page's own player run untouched (no injected auto-click/scans). */
    private var leanMode = false

    fun onFound(callback: (StreamUrl) -> Unit) {
        onFoundCallback = callback
    }

    fun isAttached(): Boolean = webView != null

    @SuppressLint("SetJavaScriptEnabled")
    fun attachTo(container: ViewGroup) {
        if (webView != null) return
        CookieManager.getInstance().setAcceptCookie(true)
        val wv = WebView(context).apply {
            // Full-size but invisible: sites that check viewport size still build their player,
            // and the user never sees or focuses it.
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // Transparent rather than INVISIBLE: Chromium only feeds dispatched touch events
            // into a page that is actually drawn, and the player pages need a tap to start.
            alpha = 0f
            visibility = View.VISIBLE
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    Log.d(TAG, "console: ${message.message()} @ ${message.sourceId()}:${message.lineNumber()}")
                    return true
                }
            }
            webViewClient = SnifferClient()
            addJavascriptInterface(SnifferJSInterface(), "Sniffer")
        }
        webView = wv
        container.addView(wv)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun load(url: String, wrapReferrer: String? = null, lean: Boolean = false) {
        val wv = webView ?: return
        leanMode = lean
        val headers = HashMap<String, String>()
        wrapReferrer?.let { headers["Referer"] = it }
        headers["User-Agent"] = USER_AGENT
        landingHost = runCatching { java.net.URI(url).host }.getOrNull()
        pageUrl = url
        wv.loadUrl(url, headers)
    }

    /**
     * Player pages only start after a tap, and the button usually lives in a cross-origin
     * iframe where injected JavaScript cannot reach. The injected script measures the biggest
     * video/iframe on the page and reports its centre; a touch dispatched at that point goes
     * through Chromium's input pipeline and lands inside the frame. Tapping blindly at the
     * middle of the page hits ad overlays instead and navigates away, so the target matters.
     */
    private fun tap(x: Float, y: Float) {
        val wv = webView ?: return
        if (x <= 0f || y <= 0f || x >= wv.width || y >= wv.height) return
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0)
        runCatching {
            wv.dispatchTouchEvent(down)
            wv.dispatchTouchEvent(up)
        }
        down.recycle()
        up.recycle()
    }

    private fun tapRatio(fx: Float, fy: Float) {
        val wv = webView ?: return
        wv.post {
            tap(wv.width * fx.coerceIn(0.02f, 0.98f), wv.height * fy.coerceIn(0.02f, 0.98f))
        }
    }

    private fun killAds(url: String): Boolean {
        val lower = url.lowercase()
        if (lower.startsWith("https://static.cloudflareinsights.com")) return true
        return AD_HOSTS.any { lower.contains(it) }
    }

    fun stop() {
        webView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.removeAllViews()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webView = null
        seen.clear()
        onFoundCallback = null
        leanMode = false
        pageUrl = null
    }

    private fun report(url: String, how: String) {
        if (url.isBlank() || !url.startsWith("http")) return
        val lower = url.lowercase()
        if (lower.contains("youtube") || lower.contains("image.tmdb") || lower.contains("doubleclick")) return
        val isPlaylist = lower.contains(".m3u8") || lower.contains(".mpd") ||
            lower.contains("manifest") || lower.contains("/playlist")
        val isFile = lower.contains(".mp4") || lower.contains(".m4v")
        if (!isPlaylist && !isFile) return
        if (!seen.add(url)) return

        val page = pageUrl
        val stream = StreamUrl(
            url = url,
            sourceName = "Sniffed:$how",
            referer = page,
            origin = page?.let { runCatching { "https://${java.net.URI(it).host}" }.getOrNull() },
            userAgent = USER_AGENT,
            cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull(),
            isDirect = true,
            mimeType = when {
                lower.contains(".m3u8") -> "application/x-mpegURL"
                lower.contains(".mpd") || lower.contains("manifest") -> "application/dash+xml"
                else -> null
            }
        )
        onFoundCallback?.invoke(stream)
    }

    private inner class SnifferClient : WebViewClient() {

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (url != null && url.startsWith("http")) pageUrl = url
            // VidUp (lean mode) runs a heavy anti-bot VM; injecting extra JS or auto-clicking
            // makes it many times slower on this TV. Its own player auto-plays and the network
            // interceptor already catches the .m3u8 manifest.
            if (!leanMode) view?.let { injectSnifferJS(it) }
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val url = request?.url?.toString() ?: return null
            if (killAds(url)) return emptyAdResponse()
            if (leanMode) {
                val lower = url.lowercase()
                val path = lower.substringBefore('?')
                // Skip decorative/analytics traffic so the TV spends its CPU on the player.
                if (lower.contains("wsrv.nl") || lower.contains("image.tmdb.org") ||
                    lower.contains("flagsapi.com") || lower.contains("cloudflareinsights") ||
                    lower.contains("umami.vidup.to") || lower.contains("gstatic.com/cv") ||
                    lower.contains("gstatic.com/cast") || lower.contains("cloudflare-terms-of-service")
                ) return emptyResource("application/javascript")
                if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                    path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".ico")
                ) return emptyResource("image/png")
                if (path.endsWith(".woff2") || path.endsWith(".woff") || path.endsWith(".ttf") ||
                    path.endsWith(".css")
                ) return emptyResource(if (path.endsWith(".css")) "text/css" else "font/woff2")
            }
            if (!leanMode) Log.d(TAG, "req: $url")
            if (url.contains(".m3u8", true) || url.contains(".mp4", true)) report(url, "network")
            return null
        }

        override fun onLoadResource(view: WebView?, url: String?) {
            super.onLoadResource(view, url)
            url?.let { if (it.contains(".m3u8", true) || it.contains(".mp4", true)) report(it, "resource") }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Ad overlays try to send the whole WebView to casino/landing pages, which ends the
            // sniff. Only top-level jumps to another site are blocked; frames are untouched.
            if (!request.isForMainFrame) return false
            val target = request.url ?: return true
            if (target.scheme != "http" && target.scheme != "https") return true
            val landing = landingHost ?: return false
            val host = target.host ?: return true
            if (sameSite(landing, host)) return false
            val path = target.toString().lowercase()
            val playerLike = path.contains("/embed") || path.contains("/e/") ||
                path.contains("/watch") || path.contains("/movie") || path.contains("/tv/")
            if (playerLike && !path.contains("casino") && !path.contains("bet")) return false
            Log.d(TAG, "blocked top-level jump: $path")
            return true
        }

        private fun sameSite(a: String, b: String): Boolean {
            val x = a.lowercase().removePrefix("www.").split('.')
            val y = b.lowercase().removePrefix("www.").split('.')
            val tailA = x.takeLast(2).joinToString(".")
            val tailB = y.takeLast(2).joinToString(".")
            return tailA == tailB
        }
    }

    private fun emptyAdResponse(): WebResourceResponse =
        WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun emptyResource(mime: String): WebResourceResponse =
        WebResourceResponse(mime, "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun injectSnifferJS(view: WebView) {
        val js = """
            (function() {
                if (window.__mytvHooked) return;
                window.__mytvHooked = true;

                function send(u, how) {
                    try { if (u && typeof u === 'string') window.Sniffer.onFound(u, how); } catch (e) {}
                }
                function scan(text, how) {
                    if (!text) return;
                    try {
                        var re = /https?:\/\/[^"'\s\\<>]+?\.(m3u8|mp4)[^"'\s\\<>]*/gi;
                        var m; while ((m = re.exec(text)) !== null) send(m[0], how);
                    } catch (e) {}
                }

                // Tap the biggest video surface on the page. The play button usually lives
                // inside that frame, and a touch at its centre reaches cross-origin frames.
                function pressTarget() {
                    try {
                        var v = document.querySelector('video');
                        if (v && !v.paused && v.currentTime > 0.5) return;
                        var best = null, bestArea = 0;
                        var items = document.querySelectorAll('video, iframe');
                        for (var i = 0; i < items.length; i++) {
                            var el = items[i], r = el.getBoundingClientRect();
                            if (r.width < 240 || r.height < 130) continue;
                            var st = window.getComputedStyle(el);
                            if (st.visibility === 'hidden' || st.display === 'none') continue;
                            if (parseFloat(st.opacity || '1') < 0.05) continue;
                            var area = r.width * r.height;
                            if (area > bestArea) { bestArea = area; best = r; }
                        }
                        if (!best) return;
                        var w = Math.max(1, window.innerWidth), h = Math.max(1, window.innerHeight);
                        var fx = (best.left + best.width / 2) / w;
                        var fy = (best.top + best.height / 2) / h;
                        if (fx > 0.01 && fx < 0.99 && fy > 0.01 && fy < 0.99) {
                            window.Sniffer.onPoint(fx, fy);
                        }
                    } catch (e) {}
                }

                // Hls.js
                function hookHls() {
                    if (!window.Hls || !window.Hls.prototype || window.Hls.prototype.__mytv) return;
                    window.Hls.prototype.__mytv = true;
                    var orig = window.Hls.prototype.loadSource;
                    window.Hls.prototype.loadSource = function(url) {
                        send(url, 'hls');
                        return orig.apply(this, arguments);
                    };
                }

                // jwplayer
                function hookJw() {
                    if (!window.jwplayer || window.jwplayer.__mytv) return;
                    var origJw = window.jwplayer;
                    var wrapped = function() {
                        var inst = origJw.apply(this, arguments);
                        if (inst && !inst.__mytv) {
                            inst.__mytv = true;
                            var origLoad = inst.load;
                            if (origLoad) {
                                inst.load = function(playlist) {
                                    try {
                                        var list = playlist && playlist.sources ? playlist.sources : (playlist && playlist.playlist ? playlist.playlist : []);
                                        for (var i = 0; i < list.length; i++) {
                                            var file = list[i].file || (list[i].sources && list[i].sources[0] && list[i].sources[0].file);
                                            if (file) send(file, 'jwplayer');
                                        }
                                    } catch (e) {}
                                    return origLoad.apply(this, arguments);
                                };
                            }
                        }
                        return inst;
                    };
                    for (var k in origJw) { try { wrapped[k] = origJw[k]; } catch (e) {} }
                    wrapped.__mytv = true;
                    window.jwplayer = wrapped;
                }

                // fetch / XHR
                if (window.fetch && !window.fetch.__mytv) {
                    var origFetch = window.fetch;
                    var wf = function() {
                        return origFetch.apply(this, arguments).then(function(r) {
                            try { r.clone().text().then(function(t) { scan(t, 'fetch'); }); } catch (e) {}
                            return r;
                        });
                    };
                    wf.__mytv = true;
                    window.fetch = wf;
                }
                if (window.XMLHttpRequest && !window.XMLHttpRequest.prototype.__mytv) {
                    window.XMLHttpRequest.prototype.__mytv = true;
                    var origOpen = window.XMLHttpRequest.prototype.open;
                    window.XMLHttpRequest.prototype.open = function() {
                        this.addEventListener('load', function() {
                            try { scan(this.responseText, 'xhr'); } catch (e) {}
                        });
                        return origOpen.apply(this, arguments);
                    };
                }

                // <video> sources
                document.addEventListener('play', function(e) {
                    var v = e.target;
                    if (!v) return;
                    if (v.src) send(v.src, 'video');
                    if (v.currentSrc) send(v.currentSrc, 'video');
                    if (v.querySelectorAll) {
                        v.querySelectorAll('source').forEach(function(s) { if (s.src) send(s.src, 'video'); });
                    }
                }, true);

                function autoClick() {
                    hookHls(); hookJw();
                    var sel = 'button, a, [role="button"], .play, [class*="play"], [id*="play"], [aria-label*="lay"], .server, [class*="server"]';
                    try {
                        document.querySelectorAll(sel).forEach(function(el) {
                            if (el.offsetParent === null) return;
                            var label = ((el.innerText || '') + ' ' + (el.getAttribute('aria-label') || '') + ' ' + (el.className || '')).toLowerCase();
                            if (/subtitle|download|share|report|settings|quality|casino|bet|ad/.test(label)) return;
                            try { el.click(); } catch (e) {}
                        });
                    } catch (e) {}
                    try {
                        var v = document.querySelector('video');
                        if (v) {
                            v.muted = true;
                            if (v.src) send(v.src, 'video');
                            if (v.currentSrc) send(v.currentSrc, 'video');
                            var p = v.play(); if (p && p.catch) p.catch(function() {});
                        }
                    } catch (e) {}
                    try {
                        console.log('MYTV text=' + (document.body ? document.body.innerText.replace(/\s+/g, ' ').slice(0, 600) : ''));
                        console.log('MYTV controls=' + Array.from(document.querySelectorAll('button,a,[role="button"]')).map(function(e) {
                            return e.tagName + ':' + ((e.innerText || e.getAttribute('aria-label') || e.className || '') + '').replace(/\s+/g, ' ').slice(0, 40);
                        }).slice(0, 25).join(' | '));
                    } catch (e) {}
                }
                autoClick();
                setTimeout(autoClick, 1500);
                setTimeout(autoClick, 4000);
                setTimeout(autoClick, 8000);
                [1200, 2800, 4500, 6500, 9000, 12000, 16000, 20000, 24000].forEach(function(t) {
                    setTimeout(pressTarget, t);
                });
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    inner class SnifferJSInterface {
        @JavascriptInterface
        fun onFound(url: String, source: String) {
            scope.launch { report(url, source) }
        }

        @JavascriptInterface
        fun onPoint(fx: Float, fy: Float) {
            tapRatio(fx, fy)
        }
    }

    companion object {
        private const val TAG = "MyTVSniff"

        /** Ad and analytics hosts that only delay playback on these player pages. */
        private val AD_HOSTS = listOf(
            "imasdk.googleapis.com",
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "heroagigo.com",
            "popads.net",
            "onclickads.net",
            "googletagmanager.com",
            "histats.com"
        )

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}