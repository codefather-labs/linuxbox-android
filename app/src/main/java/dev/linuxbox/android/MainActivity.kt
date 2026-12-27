package dev.linuxbox.android

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.linuxbox.android.desktop.DesktopOverlayScreen
import dev.linuxbox.android.desktop.DistroCatalog
import dev.linuxbox.android.desktop.DistroDownloadManager
import dev.linuxbox.android.desktop.DistroLocalHttpServer
import dev.linuxbox.android.terminal.LinuxBoxBridgeCore
import dev.linuxbox.android.terminal.TerminalRuntimeState
import dev.linuxbox.android.terminal.TerminalSandboxScreen
import dev.linuxbox.android.ui.ModernColors
import dev.linuxbox.android.ui.ModernDarkColorScheme
import java.io.File
import kotlin.concurrent.thread

enum class SandboxMode(val label: String) {
    TERMINAL_UNKERNEL("Terminal (unkernel)"),
    DISPLAY_FB0("Display (/dev/fb0)"),
    DESKTOP_QEMU("Desktop (Workspace)")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var initialMode = SandboxMode.TERMINAL_UNKERNEL
        var autoInstallAll = false
        var autoInstallToolkit = false
        var autoInstallMultitool = false
        var autoInstallCompilers = false
        if (BuildConfig.DEBUG) {
            intent?.getStringExtra("debug_callback_url")?.takeIf { it.isNotBlank() }?.let {
                dev.linuxbox.android.debug.AppCrashMonitor.persistCallbackUrl(this, it)
                dev.linuxbox.android.debug.DebugCallbackClient.emitAsync(
                    "app:launched",
                    "LinuxBox debug session connected to harness callback"
                )
            }
            if (intent?.getBooleanExtra("trigger_test_crash", false) == true) {
                thread(name = "debug-controlled-crash", isDaemon = false) {
                    Thread.sleep(1500)
                    throw RuntimeException("LinuxBox controlled debug crash test")
                }
            }
            when (intent?.getStringExtra("auto_mode")) {
                "desktop" -> initialMode = SandboxMode.DESKTOP_QEMU
                "display" -> initialMode = SandboxMode.DISPLAY_FB0
            }
            autoInstallAll = intent?.getBooleanExtra("auto_install_all", false) == true
            autoInstallToolkit = intent?.getBooleanExtra("auto_install_toolkit", false) == true
            autoInstallMultitool = intent?.getBooleanExtra("auto_install_multitool", false) == true
            autoInstallCompilers = intent?.getBooleanExtra("auto_install_compilers", false) == true
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0E1016")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0E1016"))
        )
        setContent {
            MaterialTheme(colorScheme = ModernDarkColorScheme) {
                LinuxBoxShell(
                    initialMode = initialMode,
                    autoInstallAll = autoInstallAll,
                    autoInstallToolkit = autoInstallToolkit,
                    autoInstallMultitool = autoInstallMultitool,
                    autoInstallCompilers = autoInstallCompilers
                )
            }
        }
    }
}

@Composable
fun LinuxBoxShell(
    initialMode: SandboxMode = SandboxMode.TERMINAL_UNKERNEL,
    autoInstallAll: Boolean = false,
    autoInstallToolkit: Boolean = false,
    autoInstallMultitool: Boolean = false,
    autoInstallCompilers: Boolean = false
) {
    val context = LocalContext.current
    val distrosDir = remember {
        File(context.filesDir, "distros").apply {
            mkdirs()
            val bundledAlpine = File(this, "alpine.erofs")
            if (!bundledAlpine.exists() || bundledAlpine.length() == 0L) {
                try {
                    context.assets.open("distros/alpine.erofs").use { input ->
                        bundledAlpine.outputStream().use { out -> input.copyTo(out) }
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }
    val distroServer = remember { DistroLocalHttpServer(distrosDir).apply { start() } }
    DisposableEffect(distroServer) {
        onDispose { distroServer.stop() }
    }
    val initialDistro = remember(distrosDir, distroServer) {
        val alpine = File(distrosDir, "alpine.erofs")
        if (alpine.exists() && alpine.length() > 0L) {
            distroServer.distroUrl("alpine.erofs") to "Alpine Linux 3.24"
        } else {
            null to "Base Linux 7.3"
        }
    }
    var mode by remember { mutableStateOf(initialMode) }
    var terminalState by remember { mutableStateOf(TerminalRuntimeState()) }
    var bridge by remember { mutableStateOf<LinuxBoxBridgeCore?>(null) }
    var toolkitAutoStarted by remember { mutableStateOf(false) }
    var multitoolAutoStarted by remember { mutableStateOf(false) }
    var compilersAutoStarted by remember { mutableStateOf(false) }
    var pendingMultitoolInstall by remember { mutableStateOf(false) }

    LaunchedEffect(mode, bridge, terminalState.status) {
        if (bridge != null && terminalState.status == "running") {
            bridge?.setViewMode(if (mode == SandboxMode.DISPLAY_FB0) "display" else "terminal")
        }
    }

    LaunchedEffect(autoInstallToolkit, terminalState.status, bridge) {
        if (autoInstallToolkit && !toolkitAutoStarted && terminalState.status == "running" && bridge != null) {
            toolkitAutoStarted = true
            bridge?.installDevTools("auto")
        }
    }

    LaunchedEffect(autoInstallCompilers, terminalState.status, bridge) {
        if (autoInstallCompilers && !compilersAutoStarted && terminalState.status == "running" && bridge != null) {
            compilersAutoStarted = true
            bridge?.installCompilersSuite("auto")
        }
    }

    LaunchedEffect(autoInstallMultitool, terminalState.status, bridge) {
        if (autoInstallMultitool && !multitoolAutoStarted && terminalState.status == "running" && bridge != null) {
            multitoolAutoStarted = true
            if (terminalState.detail.contains("Debian", ignoreCase = true)) {
                bridge?.installMultitool()
            } else {
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                val dm = DistroDownloadManager(distrosDir) { label, text ->
                    dev.linuxbox.android.debug.DebugCallbackClient.emitAsync(label, text)
                }
                thread(name = "multitool-debian-prepare", isDaemon = true) {
                    try {
                        if (dm.cachedFile(DistroCatalog.DEBIAN) == null) {
                            dm.download(DistroCatalog.DEBIAN)
                        }
                        val debianUrl = distroServer.distroUrl(DistroCatalog.DEBIAN.fileName!!)
                        mainHandler.post {
                            pendingMultitoolInstall = true
                            mode = SandboxMode.TERMINAL_UNKERNEL
                            bridge?.bootDistro(debianUrl, DistroCatalog.DEBIAN.displayName)
                        }
                    } catch (t: Throwable) {
                        dev.linuxbox.android.debug.DebugCallbackClient.emitAsync(
                            "app:webview-error",
                            "Failed to prepare Debian for Multitool: ${t.message}"
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingMultitoolInstall, terminalState.status, terminalState.detail, bridge) {
        if (pendingMultitoolInstall &&
            terminalState.status == "running" &&
            terminalState.detail.contains("Debian", ignoreCase = true) &&
            bridge != null
        ) {
            pendingMultitoolInstall = false
            bridge?.installMultitool()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && bridge != null) {
            val fileName = resolveDisplayName(context, uri) ?: "imported.bin"
            context.contentResolver.openInputStream(uri)?.use { stream ->
                bridge?.importStream(fileName, stream)
            }
        }
    }

    val statusDotColor = when (terminalState.status) {
        "running" -> ModernColors.Mint
        "booting", "checking" -> ModernColors.Amber
        "error" -> ModernColors.Danger
        else -> ModernColors.TextMuted
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ModernColors.Bg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ModernColors.TopBarBg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = "LinuxBox",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ModernColors.TextPrimary
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                    }

                    // Sleek Warp/Linear segmented pill
                    Surface(
                        color = ModernColors.Surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ModernColors.Border)
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            ModernSegmentTab(
                                label = "Term",
                                active = mode == SandboxMode.TERMINAL_UNKERNEL,
                                onClick = { mode = SandboxMode.TERMINAL_UNKERNEL }
                            )
                            ModernSegmentTab(
                                label = "Display",
                                active = mode == SandboxMode.DISPLAY_FB0,
                                onClick = { mode = SandboxMode.DISPLAY_FB0 }
                            )
                            ModernSegmentTab(
                                label = "Space",
                                active = mode == SandboxMode.DESKTOP_QEMU,
                                onClick = { mode = SandboxMode.DESKTOP_QEMU }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Files",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = ModernColors.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { filePicker.launch(arrayOf("*/*")) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        Text(
                            text = "Reset",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = ModernColors.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { bridge?.resetSandbox() }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
                HorizontalDivider(color = ModernColors.Border, thickness = 1.dp)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TerminalSandboxScreen(
                terminalState = terminalState,
                netBaseUrl = distroServer.baseUrl(),
                isDisplayMode = mode == SandboxMode.DISPLAY_FB0,
                initialDistroUrl = initialDistro.first,
                initialDistroName = initialDistro.second,
                onBridgeCreated = { bridge = it },
                onStateChanged = { terminalState = it },
                modifier = Modifier.fillMaxSize()
            )
            if (mode == SandboxMode.DESKTOP_QEMU) {
                DesktopOverlayScreen(
                    terminalState = terminalState,
                    bridge = bridge,
                    distroServer = distroServer,
                    distrosDir = distrosDir,
                    autoInstallAll = autoInstallAll,
                    onSwitchToTerminal = { mode = SandboxMode.TERMINAL_UNKERNEL },
                    onSwitchToDisplay = { mode = SandboxMode.DISPLAY_FB0 },
                    onScheduleMultitoolOnDebian = {
                        pendingMultitoolInstall = true
                        mode = SandboxMode.TERMINAL_UNKERNEL
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun ModernSegmentTab(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) ModernColors.SurfaceElevated else Color.Transparent,
        shape = RoundedCornerShape(7.dp),
        border = if (active) BorderStroke(1.dp, ModernColors.Border) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) ModernColors.TextPrimary else ModernColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
    return uri.lastPathSegment
}
