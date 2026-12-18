package org.schabi.newpipe.util.potoken

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.schabi.newpipe.App
import org.schabi.newpipe.extractor.services.youtube.NParamSolver
import org.schabi.newpipe.util.DeviceUtils

/**
 * Solves YouTube's {@code n} throttling parameter from {@code base.js} inside a headless
 * Android WebView using {@code yt-dlp/ejs} ({@code yt.solver.core.min.js}).
 */
object NParamSolverImpl : NParamSolver {
    private const val TAG = "NParamSolverImpl"
    private const val SOLVE_TIMEOUT_SECONDS = 25L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val requestCounter = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, PendingRequest>()

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var isPageLoaded = false
    private var pageLoadLatch = CountDownLatch(1)

    @Volatile
    private var cachedPlayerHash: Int = 0

    @Volatile
    private var cachedPreprocessedPlayer: String? = null

    private class PendingRequest {
        val latch = CountDownLatch(1)
        var resultJson: String? = null
        var error: String? = null
    }

    private class Bridge {
        @JavascriptInterface
        fun onResult(requestId: Int, resultJson: String) {
            pending[requestId]?.let {
                it.resultJson = resultJson
                it.latch.countDown()
            }
        }

        @JavascriptInterface
        fun onError(requestId: Int, error: String) {
            pending[requestId]?.let {
                it.error = error
                it.latch.countDown()
            }
        }
    }

    override fun solveNParam(playerJsCode: String, nParam: String): String? {
        if (!DeviceUtils.supportsWebView()) {
            return null
        }

        ensureWebViewLoaded()
        if (!isPageLoaded) {
            Log.e(TAG, "WebView failed to load n_solver.html")
            return null
        }

        val playerHash = playerJsCode.hashCode()
        val preprocessed = if (cachedPlayerHash == playerHash) cachedPreprocessedPlayer else null
        val isPreprocessed = preprocessed != null
        val payloadJsLiteral = JSONObject.quote(preprocessed ?: playerJsCode)

        val reqId = requestCounter.incrementAndGet()
        val req = PendingRequest()
        pending[reqId] = req

        val jsCall = "(function(){if(typeof solveChallenge==='function'){" +
            "solveChallenge($reqId, $isPreprocessed, $payloadJsLiteral, " +
            "${JSONObject.quote(nParam)});}else{" +
            "if(typeof NSolverBridge!=='undefined'){" +
            "NSolverBridge.onError($reqId, 'solveChallenge is not defined');}" +
            "}})();"

        mainHandler.post {
            webView?.evaluateJavascript(jsCall, null) ?: run {
                req.error = "WebView is null"
                req.latch.countDown()
            }
        }

        return try {
            if (!req.latch.await(SOLVE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                Log.e(TAG, "Timed out solving n-param")
                null
            } else if (req.error != null) {
                Log.e(TAG, "JS error solving n-param: ${req.error}")
                null
            } else {
                parseSolverOutput(req.resultJson, playerHash, nParam)
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } finally {
            pending.remove(reqId)
        }
    }

    private fun parseSolverOutput(
        resultJson: String?,
        playerHash: Int,
        nParam: String
    ): String? {
        if (resultJson.isNullOrEmpty()) return null
        return try {
            val root = JSONObject(resultJson)
            if (root.optString("type") != "result") {
                Log.e(TAG, "Solver returned error: $resultJson")
                return null
            }
            val preprocessed = root.optString("preprocessed_player")
            if (preprocessed.isNotEmpty()) {
                cachedPlayerHash = playerHash
                cachedPreprocessedPlayer = preprocessed
            }
            val responses = root.optJSONArray("responses") ?: return null
            if (responses.length() == 0) return null
            val first = responses.getJSONObject(0)
            if (first.optString("type") != "result") {
                Log.e(TAG, "Challenge failed: ${first.optString("error")}")
                return null
            }
            val solved = first.getJSONObject("data").optString(nParam)
            Log.d(TAG, "Solved n-param: $nParam -> $solved")
            solved.ifEmpty { null }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse solver output", e)
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebViewLoaded() {
        if (isPageLoaded && webView != null) return

        synchronized(this) {
            if (isPageLoaded && webView != null) return
            pageLoadLatch = CountDownLatch(1)
            mainHandler.post {
                val wv = WebView(App.instance)
                wv.settings.javaScriptEnabled = true
                wv.addJavascriptInterface(Bridge(), "NSolverBridge")
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        isPageLoaded = true
                        pageLoadLatch.countDown()
                    }
                }
                val libJs = App.instance.assets.open("yt.solver.lib.min.js").bufferedReader()
                    .use { it.readText() }
                val coreJs = App.instance.assets.open("yt.solver.core.min.js").bufferedReader()
                    .use { it.readText() }
                val html = """
                    <!DOCTYPE html>
                    <html><head><meta charset="utf-8">
                    <script>$libJs</script>
                    <script>
                        if (typeof lib !== "undefined") {
                            var libObj = lib.lib || lib.default || lib;
                            globalThis.meriyah = libObj.meriyah;
                            globalThis.astring = libObj.astring;
                            globalThis.require = function(name) {
                                if (name === "meriyah") return libObj.meriyah;
                                if (name === "astring") return libObj.astring;
                                throw new Error("Unknown module: " + name);
                            };
                        }
                    </script>
                    <script>$coreJs</script>
                    <script>
                        function solveChallenge(requestId, isPreprocessed, playerData, nParam) {
                            try {
                                var input = isPreprocessed
                                    ? {
                                        type: "preprocessed",
                                        preprocessed_player: playerData,
                                        requests: [{ type: "n", challenges: [nParam] }]
                                    }
                                    : {
                                        type: "player",
                                        player: playerData,
                                        requests: [{ type: "n", challenges: [nParam] }],
                                        output_preprocessed: true
                                    };
                                var out = jsc.default(input);
                                NSolverBridge.onResult(requestId, JSON.stringify(out));
                            } catch (e) {
                                NSolverBridge.onError(requestId, String(e));
                            }
                        }
                    </script>
                    </head><body></body></html>
                """.trimIndent()
                wv.loadDataWithBaseURL(
                    "https://localhost/",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
                webView = wv
            }
            try {
                pageLoadLatch.await(10, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}
