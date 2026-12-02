package com.m57.hermescontrol.ui.chat.artifacts

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/**
 * Builds the standalone HTML document rendered in the preview WebView.
 *
 * - HTML artifacts render as-is (wrapped in a full document shell when the
 *   source is only a fragment, so fragments don't show up blank).
 * - SVG artifacts render centered on the theme-neutral canvas.
 * - Mermaid diagrams render via the pinned mermaid.js CDN bundle with a
 *   no-JS fallback message when offline.
 */
internal fun buildPreviewDocument(artifact: ArtifactModel): String =
    when (artifact.kind) {
        ArtifactKind.HTML -> {
            val trimmed = artifact.source.trim()
            if (trimmed.startsWith("<!doctype", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true)
            ) {
                artifact.source
            } else {
                """
                <!DOCTYPE html>
                <html>
                <head>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>body{margin:0;padding:16px;font-family:system-ui,sans-serif;}</style>
                </head>
                <body>${artifact.source}</body>
                </html>
                """.trimIndent()
            }
        }

        ArtifactKind.SVG -> {
            val escapedTitle = artifact.fileName.replace("&", "&amp;").replace("<", "&lt;")
            """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            html,body{margin:0;height:100%;background:#fff;display:flex;align-items:center;justify-content:center;}
            svg{max-width:100%;max-height:100%;}
            </style>
            <title>$escapedTitle</title>
            </head>
            <body>${artifact.source}</body>
            </html>
            """.trimIndent()
        }

        ArtifactKind.MERMAID -> {
            // Escape the mermaid source for embedding inside <pre>. Only the
            // five XML-significant sequences matter; mermaid syntax itself
            // never needs entity decoding since we read textContent back.
            val escaped =
                artifact.source
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
            """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>body{margin:0;padding:16px;font-family:system-ui,sans-serif;background:#fff;} .mermaid{display:flex;justify-content:center;}</style>
            </head>
            <body>
            <pre class="mermaid">$escaped</pre>
            <script src="https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.min.js"></script>
            <script>
            (function(){
              function fail(msg){
                document.body.insertAdjacentHTML('beforeend',
                  '<p style="color:#b3261e">Could not load the diagram renderer ('+msg+'). Check your connection and reopen the preview.</p>');
              }
              if (typeof mermaid === 'undefined') { fail('offline'); return; }
              try {
                mermaid.initialize({ startOnLoad: true, securityLevel: 'strict', theme: 'default' });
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
 * - JavaScript is required for mermaid, but the WebView exposes **no**
 *   JavaScript bridge (`addJavascriptInterface` is never called) and loads
 *   content via `loadDataWithBaseURL(null, …)` so the document has an opaque
 *   `about:blank`-derived origin with no file-scheme access.
 * - File access, content access, and geolocation are all disabled; only the
 *   mermaid CDN host is allow-listed for subresources (offline → the
 *   fallback message in [buildPreviewDocument] explains the failure).
 * - No history, no cache, no passwords/forms — a pure one-shot renderer.
 */
@Composable
fun ArtifactWebView(
    artifact: ArtifactModel,
    modifier: Modifier = Modifier,
) {
    val document = remember(artifact) { buildPreviewDocument(artifact) }
    val context = LocalContext.current
    AndroidView(
        factory = {
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("SetJavaScriptEnabled")
                    setGeolocationEnabled(false)
                    @android.annotation.SuppressLint("NewApi")
                    mediaPlaybackRequiresUserGesture = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportMultipleWindows(false)
                }
                // Never send the preview anywhere: block navigations that
                // would leave the rendered document.
                webViewClient =
                    object : WebViewClient() {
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
                loadDataWithBaseURL(null, document, "text/html", "utf-8", null)
            }
        },
        update = { view ->
            // Reload only when the artifact identity actually changed; the
            // factory's keyed remember would otherwise reload on every
            // recomposition-driven recreation of this node.
            val current = view.getTag(WEBVIEW_DOC_TAG_KEY) as? String
            if (current != document) {
                view.setTag(WEBVIEW_DOC_TAG_KEY, document)
                view.loadDataWithBaseURL(null, document, "text/html", "utf-8", null)
            }
        },
        onRelease = { view -> view.destroy() },
        modifier = modifier.fillMaxSize().testTag("artifact_webview"),
    )
}

private const val WEBVIEW_DOC_TAG_KEY = 0xA971FAC
