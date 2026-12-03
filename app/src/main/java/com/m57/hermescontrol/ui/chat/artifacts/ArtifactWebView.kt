package com.m57.hermescontrol.ui.chat.artifacts

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/**
 * Builds the standalone HTML document rendered in the preview WebView.
 *
 * - HTML artifacts render as-is when they are already a full document; fragments are
 *   wrapped in a theme-aware document shell so they match dark/light mode.
 * - SVG artifacts render centered on a theme-aware canvas (using a subtle light card
 *   in dark mode so dark-stroke SVGs stay legible without a full-screen white flash).
 * - Mermaid diagrams render via the pinned mermaid.js CDN bundle using the matching
 *   dark/default Mermaid theme, reporting offline or syntax errors to the console.
 */
internal fun buildPreviewDocument(
    artifact: ArtifactModel,
    isDarkTheme: Boolean = false,
): String =
    when (artifact.kind) {
        ArtifactKind.HTML -> {
            val trimmed = artifact.source.trim()
            if (trimmed.startsWith("<!doctype", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true)
            ) {
                artifact.source
            } else {
                val bg = if (isDarkTheme) "#16161a" else "#ffffff"
                val fg = if (isDarkTheme) "#e6e6eb" else "#1c1b1f"
                val scheme = if (isDarkTheme) "dark" else "light"
                """
                <!DOCTYPE html>
                <html>
                <head>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="$scheme">
                <style>
                html,body{margin:0;padding:16px;font-family:system-ui,sans-serif;background:$bg;color:$fg;}
                </style>
                </head>
                <body>${artifact.source}</body>
                </html>
                """.trimIndent()
            }
        }

        ArtifactKind.SVG -> {
            val escapedTitle = artifact.fileName.replace("&", "&amp;").replace("<", "&lt;")
            val outerBg = if (isDarkTheme) "#16161a" else "#ffffff"
            val stageStyle =
                if (isDarkTheme) {
                    "background:#ffffff;border-radius:12px;padding:16px;max-width:calc(100% - 32px);" +
                        "display:flex;align-items:center;justify-content:center;box-sizing:border-box;"
                } else {
                    "padding:16px;max-width:100%;display:flex;" +
                        "align-items:center;justify-content:center;box-sizing:border-box;"
                }
            """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            html,body{margin:0;min-height:100vh;background:$outerBg;display:flex;align-items:center;justify-content:center;}
            .svg-stage{$stageStyle}
            svg{max-width:100%;height:auto;display:block;}
            </style>
            <title>$escapedTitle</title>
            </head>
            <body><div class="svg-stage">${artifact.source}</div></body>
            </html>
            """.trimIndent()
        }

        ArtifactKind.MERMAID -> {
            // Escape the mermaid source for embedding inside <pre>. Only the
            // XML-significant sequences matter; mermaid reads textContent back.
            val escaped =
                artifact.source
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
            val bg = if (isDarkTheme) "#16161a" else "#ffffff"
            val fg = if (isDarkTheme) "#e6e6eb" else "#1c1b1f"
            val errColor = if (isDarkTheme) "#ffb4ab" else "#b3261e"
            val mermaidTheme = if (isDarkTheme) "dark" else "default"
            """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            body{margin:0;padding:16px;font-family:system-ui,sans-serif;background:$bg;color:$fg;}
            .mermaid{display:flex;justify-content:center;}
            </style>
            </head>
            <body>
            <pre class="mermaid">$escaped</pre>
            <script src="https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.min.js"></script>
            <script>
            (function(){
              function fail(msg){
                console.error('Mermaid: ' + msg);
                document.body.insertAdjacentHTML('beforeend',
                  '<p style="color:$errColor">Could not load the diagram renderer ('+msg+'). Check your connection and reload the preview.</p>');
              }
              if (typeof mermaid === 'undefined') { fail('offline'); return; }
              try {
                mermaid.initialize({ startOnLoad: true, securityLevel: 'strict', theme: '$mermaidTheme' });
              } catch (e) { fail(e && e.message || e); }
            })();
            </script>
            </body>
            </html>
            """.trimIndent()
        }
    }

/**
 * Sandboxed WebView for artifact previews (HTML / SVG / Mermaid).
 *
 * Security posture:
 * - JavaScript is required for interactive HTML and Mermaid, but the WebView exposes
 *   **no** JavaScript bridge (`addJavascriptInterface` is never called) and loads
 *   content via `loadDataWithBaseURL(null, ...)` so the document has an opaque
 *   `about:blank`-derived origin with no file-scheme access.
 * - File access and content access are disabled; only the Mermaid CDN host is
 *   allow-listed for subresources (offline shows a fallback message in the document).
 * - No history, no DOM storage, no multiple windows: a pure one-shot renderer.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ArtifactWebView(
    artifact: ArtifactModel,
    isDarkTheme: Boolean,
    reloadSignal: Int = 0,
    onLoadingChanged: (Boolean) -> Unit = {},
    onError: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val document = remember(artifact, isDarkTheme) { buildPreviewDocument(artifact, isDarkTheme) }
    val currentOnLoadingChanged = rememberUpdatedState(onLoadingChanged)
    val currentOnError = rememberUpdatedState(onError)
    val context = LocalContext.current

    AndroidView(
        factory = {
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    mediaPlaybackRequiresUserGesture = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportMultipleWindows(false)
                }
                webChromeClient =
                    object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                            if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                val msg = consoleMessage.message()?.trim().orEmpty()
                                if (msg.isNotEmpty()) {
                                    currentOnError.value(msg)
                                }
                            }
                            return super.onConsoleMessage(consoleMessage)
                        }
                    }
                // Never send the preview anywhere: block navigations that
                // would leave the rendered document.
                webViewClient =
                    object : WebViewClient() {
                        override fun onPageStarted(
                            view: WebView,
                            url: String?,
                            favicon: Bitmap?,
                        ) {
                            currentOnLoadingChanged.value(true)
                        }

                        override fun onPageFinished(
                            view: WebView,
                            url: String?,
                        ) {
                            currentOnLoadingChanged.value(false)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = true

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val url = request.url?.toString().orEmpty()
                            val isMainFrame = request.isForMainFrame
                            val isAllowListedCdn =
                                url.startsWith("https://cdn.jsdelivr.net/npm/mermaid@")
                            // Main frame is our injected document (about:blank);
                            // subresources are limited to the mermaid bundle.
                            if (!isMainFrame && !isAllowListedCdn) {
                                return WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    403,
                                    "Blocked",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                            return super.shouldInterceptRequest(view, request)
                        }
                    }
            }
        },
        update = { view ->
            val loadKey = document to reloadSignal
            if (view.tag != loadKey) {
                view.tag = loadKey
                currentOnLoadingChanged.value(true)
                view.loadDataWithBaseURL(null, document, "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
        modifier = modifier.fillMaxSize().testTag("artifact_webview"),
    )
}
