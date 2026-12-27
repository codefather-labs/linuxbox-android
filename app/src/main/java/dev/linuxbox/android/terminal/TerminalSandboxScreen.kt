package dev.linuxbox.android.terminal

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import dev.linuxbox.android.ui.ModernColors

private const val RUNTIME_INDEX_URL =
    "https://appassets.androidplatform.net/assets/web-runtime/index.html"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TerminalSandboxScreen(
    terminalState: TerminalRuntimeState,
    netBaseUrl: String,
    isDisplayMode: Boolean = false,
    initialDistroUrl: String? = null,
    initialDistroName: String? = null,
    onBridgeCreated: (LinuxBoxBridgeCore) -> Unit,
    onStateChanged: (TerminalRuntimeState) -> Unit,
    modifier: Modifier = Modifier
) {
    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    var rightClickMode by remember { mutableStateOf(false) }
    var bridgeRef by remember { mutableStateOf<LinuxBoxBridgeCore?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ModernColors.Bg)
            .imePadding()
            .navigationBarsPadding()
    ) {
        // Edge-to-edge ultra-clean terminal canvas
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { context ->
                val assetLoader = WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                    .build()

                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.parseColor("#0B0D12"))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                    val dispatcher = object : JsDispatcher {
                        override fun evaluateJs(script: String) {
                            post { evaluateJavascript(script, null) }
                        }
                    }
                    val core = LinuxBoxBridgeCore(
                        dispatcher = dispatcher,
                        onStateUpdated = onStateChanged
                    )
                    bridgeRef = core
                    onBridgeCreated(core)

                    addJavascriptInterface(LinuxBoxJavascriptInterface(core), "LinuxBoxAndroid")

                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                            core.onRuntimeLog("[WebView:${msg.messageLevel()}] ${msg.message()}")
                            return super.onConsoleMessage(msg)
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            if (request.url.host != "appassets.androidplatform.net") {
                                return null
                            }
                            val response = assetLoader.shouldInterceptRequest(request.url)
                            if (response != null && request.url.path?.endsWith(".wasm") == true) {
                                response.mimeType = "application/wasm"
                            }
                            return response
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            core.onWebViewReady(url)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request.isForMainFrame) {
                                core.onRuntimeLog(
                                    "WebView main frame error ${error.errorCode}: ${error.description} (${request.url})"
                                )
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView,
                            detail: RenderProcessGoneDetail
                        ): Boolean {
                            dev.linuxbox.android.debug.AppCrashMonitor.reportWebViewCrash(
                                didCrash = detail.didCrash(),
                                rendererPriorityAtExit = detail.rendererPriorityAtExit()
                            )
                            return false
                        }
                    }

                    val launchUrl = Uri.parse(RUNTIME_INDEX_URL).buildUpon().apply {
                        appendQueryParameter("netBase", netBaseUrl)
                        if (!initialDistroUrl.isNullOrBlank()) {
                            appendQueryParameter("distro", initialDistroUrl)
                        }
                        if (!initialDistroName.isNullOrBlank()) {
                            appendQueryParameter("distroName", initialDistroName)
                        }
                    }.build().toString()
                    loadUrl(launchUrl)
                }
            }
        )

        HorizontalDivider(color = ModernColors.Border, thickness = 1.dp)

        if (isDisplayMode) {
            DisplayControlBar(
                rightClickMode = rightClickMode,
                onToggleRightClick = {
                    rightClickMode = !rightClickMode
                    bridgeRef?.setMouseButton(if (rightClickMode) "right" else "left")
                },
                onLaunchOpenbox = { bridgeRef?.launchDesktop("openbox") },
                onLaunchXfce = { bridgeRef?.launchDesktop("xfce") },
                onStopGui = { bridgeRef?.stopDesktop() }
            )
        } else {
            ExtraKeysBar(
                ctrlActive = ctrlActive,
                altActive = altActive,
                onKeyPress = { key ->
                    when (key) {
                        ExtraKey.CTRL -> ctrlActive = !ctrlActive
                        ExtraKey.ALT -> altActive = !altActive
                        else -> {
                            val seq = ExtraKeysEncoder.encodeKey(key, ctrlActive, altActive)
                            bridgeRef?.sendTerminalInput(seq)
                            ctrlActive = false
                            altActive = false
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun DisplayControlBar(
    rightClickMode: Boolean,
    onToggleRightClick: () -> Unit,
    onLaunchOpenbox: () -> Unit,
    onLaunchXfce: () -> Unit,
    onStopGui: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ModernColors.TopBarBg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onToggleRightClick,
            modifier = Modifier.height(34.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            border = BorderStroke(1.dp, if (rightClickMode) ModernColors.Accent else ModernColors.Border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (rightClickMode) ModernColors.Accent.copy(alpha = 0.22f) else ModernColors.Surface,
                contentColor = if (rightClickMode) ModernColors.AccentSoft else ModernColors.TextPrimary
            )
        ) {
            Text(if (rightClickMode) "R-Click" else "L-Click", fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        OutlinedButton(
            onClick = onLaunchOpenbox,
            modifier = Modifier.height(34.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            border = BorderStroke(1.dp, ModernColors.Mint),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ModernColors.Surface,
                contentColor = ModernColors.Mint
            )
        ) {
            Text("Openbox", fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        OutlinedButton(
            onClick = onLaunchXfce,
            modifier = Modifier.height(34.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            border = BorderStroke(1.dp, ModernColors.Accent),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ModernColors.Surface,
                contentColor = ModernColors.AccentSoft
            )
        ) {
            Text("Ubuntu XFCE", fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        OutlinedButton(
            onClick = onStopGui,
            modifier = Modifier.height(34.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            border = BorderStroke(1.dp, ModernColors.Danger.copy(alpha = 0.6f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ModernColors.Surface,
                contentColor = ModernColors.Danger
            )
        ) {
            Text("Stop GUI", fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun ExtraKeysBar(
    ctrlActive: Boolean,
    altActive: Boolean,
    onKeyPress: (ExtraKey) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ModernColors.TopBarBg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ExtraKey.entries.forEach { key ->
            val isActive = (key == ExtraKey.CTRL && ctrlActive) || (key == ExtraKey.ALT && altActive)
            val displayLabel = when (key) {
                ExtraKey.ESC -> "Esc"
                ExtraKey.TAB -> "Tab"
                ExtraKey.CTRL -> "Ctrl"
                ExtraKey.ALT -> "Alt"
                else -> key.label
            }
            OutlinedButton(
                onClick = { onKeyPress(key) },
                modifier = Modifier.height(34.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
                border = BorderStroke(
                    1.dp,
                    if (isActive) ModernColors.Accent else ModernColors.Border
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isActive) ModernColors.Accent.copy(alpha = 0.22f) else ModernColors.Surface,
                    contentColor = if (isActive) ModernColors.AccentSoft else ModernColors.TextPrimary
                )
            ) {
                Text(
                    text = displayLabel,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp
                )
            }
        }
    }
}
