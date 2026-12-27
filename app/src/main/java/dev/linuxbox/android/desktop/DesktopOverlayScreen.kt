package dev.linuxbox.android.desktop

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.linuxbox.android.terminal.LinuxBoxBridgeCore
import dev.linuxbox.android.terminal.TerminalRuntimeState
import dev.linuxbox.android.ui.ModernColors
import dev.linuxbox.android.vnc.DesktopVmScreen
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

data class ParsedTelemetry(
    val kernelRelease: String = "7.3.8+",
    val arch: String = "aarch64",
    val uptimeSeconds: Int = 0,
    val memTotalMb: Int = 256,
    val memUsedMb: Int = 12,
    val fb0Present: Boolean = true,
    val distroName: String = "Base Linux 7.3",
    val processes: List<String> = listOf("PID USER COMMAND", "1 root /init", "12 root /bin/sh")
)

data class ParsedFsEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val sizeBytes: Long
)

@Composable
fun DesktopOverlayScreen(
    terminalState: TerminalRuntimeState,
    bridge: LinuxBoxBridgeCore?,
    distroServer: DistroLocalHttpServer,
    distrosDir: File,
    autoInstallAll: Boolean = false,
    onSwitchToTerminal: () -> Unit,
    onSwitchToDisplay: () -> Unit = {},
    onScheduleMultitoolOnDebian: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestBridge by rememberUpdatedState(bridge)
    val latestSwitchToTerminal by rememberUpdatedState(onSwitchToTerminal)
    val latestSwitchToDisplay by rememberUpdatedState(onSwitchToDisplay)
    val latestScheduleMultitool by rememberUpdatedState(onScheduleMultitoolOnDebian)
    val distroManager = remember {
        DistroDownloadManager(distrosDir) { label, text ->
            dev.linuxbox.android.debug.DebugCallbackClient.emitAsync(label, text)
        }
    }
    val windowManager = remember { DesktopWindowManager() }
    var windowState by remember {
        mutableStateOf(
            if (autoInstallAll) windowManager.openOrFocus(DesktopApp.DISTROS) else windowManager.state
        )
    }
    var currentPath by remember { mutableStateOf("/") }
    var distroStatus by remember { mutableStateOf("Choose a distribution to boot or install") }
    var activeDistroId by remember { mutableStateOf("base") }
    var installProgressById by remember { mutableStateOf<Map<String, DistroInstallProgress>>(emptyMap()) }
    var queueRunning by remember { mutableStateOf(false) }
    var queueIndex by remember { mutableStateOf(0) }
    var queueTotal by remember { mutableStateOf(0) }
    var queueCurrentName by remember { mutableStateOf("") }

    fun startInstallAll() {
        if (queueRunning) return
        queueRunning = true
        distroStatus = "Installing all distributions sequentially..."
        thread(name = "distro-install-all", isDaemon = true) {
            try {
                distroManager.installAllSequential(
                    onDistroProgress = { progress ->
                        mainHandler.post {
                            installProgressById = installProgressById + (progress.distroId to progress)
                        }
                    },
                    onQueueProgress = { idx, total, spec ->
                        mainHandler.post {
                            queueIndex = idx
                            queueTotal = total
                            queueCurrentName = spec.displayName
                            distroStatus = "Installing $idx of $total — ${spec.displayName}"
                        }
                    }
                )
                mainHandler.post {
                    queueRunning = false
                    activeDistroId = DistroCatalog.ALPINE.id
                    distroStatus = "All distributions verified — booting Alpine 3.24"
                    latestBridge?.bootDistro(
                        distroServer.distroUrl(DistroCatalog.ALPINE.fileName!!),
                        DistroCatalog.ALPINE.displayName
                    )
                    latestSwitchToTerminal()
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    queueRunning = false
                    distroStatus = "Installation failed: ${t.message}"
                }
            }
        }
    }

    var autoTriggered by remember { mutableStateOf(false) }
    LaunchedEffect(autoInstallAll, terminalState.status) {
        if (autoInstallAll && !autoTriggered && terminalState.status == "running") {
            autoTriggered = true
            startInstallAll()
        }
    }

    val telemetry = remember(terminalState.telemetryJson) {
        parseTelemetryJson(terminalState.telemetryJson)
    }
    val dirEntries = remember(terminalState.directoryJson) {
        parseDirectoryJson(terminalState.directoryJson)
    }

    LaunchedEffect(bridge, terminalState.status) {
        if (terminalState.status == "running") {
            bridge?.requestTelemetry()
            bridge?.requestDirectory(currentPath)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ModernColors.Bg)
            .navigationBarsPadding()
    ) {
        // Workspace content area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            when (windowState.activeWindow) {
                DesktopApp.MONITOR -> ModernMonitorContent(
                    telemetry = telemetry,
                    onRefresh = { latestBridge?.requestTelemetry() }
                )
                DesktopApp.FILES -> ModernFilesContent(
                    currentPath = currentPath,
                    entries = dirEntries,
                    onNavigate = { nextPath ->
                        currentPath = nextPath
                        latestBridge?.requestDirectory(nextPath)
                    }
                )
                DesktopApp.DISTROS -> ModernDistrosContent(
                    activeDistroId = activeDistroId,
                    statusText = distroStatus,
                    progressById = installProgressById,
                    queueRunning = queueRunning,
                    queueIndex = queueIndex,
                    queueTotal = queueTotal,
                    queueCurrentName = queueCurrentName,
                    isCached = { spec -> distroManager.cachedFile(spec) != null },
                    onInstallAll = { startInstallAll() },
                    onInstallDevTools = {
                        latestBridge?.installDevTools("auto")
                        latestSwitchToTerminal()
                    },
                    onInstallCompilersSuite = {
                        latestBridge?.installCompilersSuite("auto")
                        latestSwitchToTerminal()
                    },
                    onInstallMultitool = {
                        if (terminalState.status == "running" &&
                            terminalState.detail.contains("Debian", ignoreCase = true)
                        ) {
                            latestBridge?.installMultitool()
                            latestSwitchToTerminal()
                        } else {
                            val debian = DistroCatalog.DEBIAN
                            val currentProgress = installProgressById[debian.id]
                            val isBusy = queueRunning || (currentProgress != null &&
                                currentProgress.stage != DistroInstallStage.DONE &&
                                currentProgress.stage != DistroInstallStage.ERROR)
                            if (!isBusy) {
                                distroStatus = "Preparing Debian 13 (glibc) for Harness Multitool..."
                                thread(name = "multitool-debian-download", isDaemon = true) {
                                    try {
                                        if (distroManager.cachedFile(debian) == null) {
                                            distroManager.download(debian) { progress ->
                                                mainHandler.post {
                                                    installProgressById = installProgressById + (debian.id to progress)
                                                }
                                            }
                                        }
                                        val localUrl = distroServer.distroUrl(debian.fileName!!)
                                        mainHandler.post {
                                            activeDistroId = debian.id
                                            distroStatus = "Booting Debian 13 & installing Harness Multitool..."
                                            latestScheduleMultitool()
                                            latestBridge?.bootDistro(localUrl, debian.displayName)
                                        }
                                    } catch (t: Throwable) {
                                        mainHandler.post {
                                            distroStatus = "Multitool prep failed: ${t.message}"
                                        }
                                    }
                                }
                            }
                        }
                    },
                    onLaunchDesktop = { env ->
                        latestBridge?.launchDesktop(env)
                        latestSwitchToDisplay()
                    },
                    onInstallDesktop = { env ->
                        latestBridge?.installDesktop(env)
                        latestSwitchToTerminal()
                    },
                    onSelectDistro = { spec ->
                        val currentProgress = installProgressById[spec.id]
                        val isBusy = queueRunning || (currentProgress != null &&
                            currentProgress.stage != DistroInstallStage.DONE &&
                            currentProgress.stage != DistroInstallStage.ERROR)
                        if (isBusy) return@ModernDistrosContent

                        if (spec.fileName == null) {
                            activeDistroId = spec.id
                            distroStatus = "Booting ${spec.displayName}..."
                            latestBridge?.bootDistro(null, spec.displayName)
                            latestSwitchToTerminal()
                        } else {
                            distroStatus = "Downloading ${spec.displayName}..."
                            thread(name = "distro-downloader", isDaemon = true) {
                                try {
                                    distroManager.download(spec) { progress ->
                                        mainHandler.post {
                                            installProgressById = installProgressById + (spec.id to progress)
                                        }
                                    }
                                    val localUrl = distroServer.distroUrl(spec.fileName)
                                    mainHandler.post {
                                        activeDistroId = spec.id
                                        distroStatus = "Verified SHA-256 — booting ${spec.displayName}"
                                        latestBridge?.bootDistro(localUrl, spec.displayName)
                                        latestSwitchToTerminal()
                                    }
                                } catch (t: Throwable) {
                                    mainHandler.post {
                                        distroStatus = "Download failed: ${t.message}"
                                    }
                                }
                            }
                        }
                    }
                )
                DesktopApp.QEMU_VNC -> DesktopVmScreen(modifier = Modifier.fillMaxSize())
                DesktopApp.TERMINAL -> {
                    LaunchedEffect(Unit) { onSwitchToTerminal() }
                }
            }
        }

        HorizontalDivider(color = ModernColors.Border, thickness = 1.dp)

        // Clean bottom navigation bar
        ModernWorkspaceNav(
            activeApp = windowState.activeWindow,
            onSelect = { app ->
                windowState = windowManager.openOrFocus(app)
                if (app == DesktopApp.MONITOR) latestBridge?.requestTelemetry()
                if (app == DesktopApp.FILES) latestBridge?.requestDirectory(currentPath)
            }
        )
    }
}

@Composable
private fun ModernMonitorContent(
    telemetry: ParsedTelemetry,
    onRefresh: () -> Unit
) {
    val memFraction = if (telemetry.memTotalMb > 0) {
        (telemetry.memUsedMb.toFloat() / telemetry.memTotalMb.toFloat()).coerceIn(0.03f, 1f)
    } else 0.1f

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "System Monitor",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ModernColors.TextPrimary
                )
                Text(
                    text = "Linux ${telemetry.kernelRelease} • ${telemetry.arch} • up ${telemetry.uptimeSeconds}s",
                    fontSize = 12.sp,
                    color = ModernColors.TextSecondary
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, ModernColors.Border)
            ) {
                Text("Refresh", fontSize = 12.sp, color = ModernColors.TextPrimary)
            }
        }

        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Memory", fontSize = 12.sp, color = ModernColors.TextSecondary)
                        Text(
                            "${telemetry.memUsedMb} / ${telemetry.memTotalMb} MB",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ModernColors.TextPrimary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { memFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = ModernColors.Accent,
                        trackColor = ModernColors.SurfaceElevated
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Framebuffer", fontSize = 12.sp, color = ModernColors.TextSecondary)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (telemetry.fb0Present) ModernColors.Mint else ModernColors.Danger)
                        )
                        Text(
                            text = if (telemetry.fb0Present) "/dev/fb0 Ready (800×600)" else "Unavailable",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ModernColors.TextPrimary
                        )
                    }
                }
            }
        }

        Text(
            text = "Processes",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = ModernColors.TextSecondary
        )

        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(telemetry.processes) { line ->
                    Text(
                        text = line,
                        color = ModernColors.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ModernFilesContent(
    currentPath: String,
    entries: List<ParsedFsEntry>,
    onNavigate: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text(
                text = "Guest Filesystem",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = ModernColors.TextPrimary
            )
            Text(
                text = currentPath,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = ModernColors.AccentSoft
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("/", "/shared", "/etc", "/proc").forEach { quick ->
                val active = currentPath == quick
                Surface(
                    color = if (active) ModernColors.Accent.copy(alpha = 0.2f) else ModernColors.Surface,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (active) ModernColors.Accent else ModernColors.Border),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigate(quick) }
                ) {
                    Text(
                        text = quick,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = if (active) ModernColors.AccentSoft else ModernColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(entries) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = entry.isDir) { onNavigate(entry.path) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (entry.isDir) "${entry.name}/" else entry.name,
                            color = if (entry.isDir) ModernColors.AccentSoft else ModernColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                        Text(
                            text = if (entry.isDir) "Folder" else "${entry.sizeBytes} B",
                            color = ModernColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernDistrosContent(
    activeDistroId: String,
    statusText: String,
    progressById: Map<String, DistroInstallProgress>,
    queueRunning: Boolean,
    queueIndex: Int,
    queueTotal: Int,
    queueCurrentName: String,
    isCached: (DistroSpec) -> Boolean,
    onInstallAll: () -> Unit,
    onInstallDevTools: () -> Unit,
    onInstallCompilersSuite: () -> Unit,
    onInstallMultitool: () -> Unit,
    onLaunchDesktop: (String) -> Unit,
    onInstallDesktop: (String) -> Unit,
    onSelectDistro: (DistroSpec) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Distributions",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ModernColors.TextPrimary
                )
                Text(
                    text = statusText,
                    fontSize = 12.sp,
                    color = ModernColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                enabled = !queueRunning,
                onClick = onInstallAll,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ModernColors.Accent,
                    contentColor = Color.White,
                    disabledContainerColor = ModernColors.SurfaceElevated
                )
            ) {
                Text(
                    text = if (queueRunning) "$queueIndex / $queueTotal" else "Install All",
                    fontSize = 12.sp
                )
            }
        }

        if (queueRunning && queueTotal > 0) {
            val overallFraction = ((queueIndex - 1).coerceAtLeast(0).toFloat() / queueTotal.toFloat())
                .coerceIn(0.05f, 1f)
            Surface(
                color = ModernColors.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ModernColors.Accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Queue ($queueIndex/$queueTotal): $queueCurrentName",
                        color = ModernColors.AccentSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    LinearProgressIndicator(
                        progress = { overallFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = ModernColors.Accent,
                        trackColor = ModernColors.SurfaceElevated
                    )
                }
            }
        }

        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Dev Toolkit Bundle",
                        color = ModernColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "bash • curl • wget • python3 • git • docker • nano • htop • jq • systemd",
                        color = ModernColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onInstallDevTools,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, ModernColors.Mint)
                ) {
                    Text("Install", color = ModernColors.Mint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Harness Multitool (aarch64) official installer card
        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Accent.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Harness Multitool (aarch64)",
                        color = ModernColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "harness-multitool.dev • Auto-switches to Debian 13 (glibc)",
                        color = ModernColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onInstallMultitool,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, ModernColors.Accent)
                ) {
                    Text("Install", color = ModernColors.AccentSoft, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Compilers & C Libraries + Everyday Dev Stack card
        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Compilers & Dev Stack",
                        color = ModernColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "C/C++ (gcc/g++/cmake) • OpenSSL/SQLite3/zlib • Go • Rust/cargo • rg/tmux/jq",
                        color = ModernColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onInstallCompilersSuite,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, ModernColors.Mint)
                ) {
                    Text("Install", color = ModernColors.Mint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Graphical Desktop Environments (/dev/fb0): Openbox + Ubuntu-style XFCE
        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Graphical Desktops (/dev/fb0)",
                    color = ModernColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Openbox Desktop", color = ModernColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Fast & lightweight • openbox + tint2 + xterm", color = ModernColors.TextSecondary, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onInstallDesktop("openbox") },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, ModernColors.Border)
                        ) {
                            Text("Install", color = ModernColors.TextSecondary, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onLaunchDesktop("openbox") },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, ModernColors.Mint)
                        ) {
                            Text("Launch", color = ModernColors.Mint, fontSize = 11.sp)
                        }
                    }
                }
                HorizontalDivider(color = ModernColors.Border, thickness = 1.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ubuntu-style XFCE", color = ModernColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Full Linux desktop • xfce4 + dbus", color = ModernColors.TextSecondary, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onInstallDesktop("xfce") },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, ModernColors.Border)
                        ) {
                            Text("Install", color = ModernColors.TextSecondary, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onLaunchDesktop("xfce") },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, ModernColors.Accent)
                        ) {
                            Text("Launch", color = ModernColors.AccentSoft, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(DistroCatalog.ALL) { spec ->
                val active = spec.id == activeDistroId
                val progress = progressById[spec.id]
                val isInstalling = progress != null &&
                    (progress.stage == DistroInstallStage.DOWNLOADING ||
                        progress.stage == DistroInstallStage.VERIFYING ||
                        progress.stage == DistroInstallStage.FINALIZING)
                val cached = spec.fileName == null || isCached(spec)

                Surface(
                    color = ModernColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (active || isInstalling) ModernColors.Accent else ModernColors.Border
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = spec.displayName,
                                    color = ModernColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = spec.subtitle,
                                    color = ModernColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            OutlinedButton(
                                enabled = !isInstalling,
                                onClick = { onSelectDistro(spec) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (cached) ModernColors.Accent else ModernColors.Border
                                )
                            ) {
                                Text(
                                    text = when {
                                        isInstalling -> "${progress?.percent ?: 0}%"
                                        cached -> "Boot"
                                        else -> "Install"
                                    },
                                    color = if (isInstalling) ModernColors.TextMuted else ModernColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        if (progress != null && progress.stage != DistroInstallStage.DONE) {
                            val barColor = when (progress.stage) {
                                DistroInstallStage.ERROR -> ModernColors.Danger
                                DistroInstallStage.VERIFYING, DistroInstallStage.FINALIZING -> ModernColors.Mint
                                else -> ModernColors.Accent
                            }
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = barColor,
                                trackColor = ModernColors.SurfaceElevated
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = when (progress.stage) {
                                        DistroInstallStage.DOWNLOADING ->
                                            "Downloading ${formatMb(progress.bytesRead)} / ${formatMb(progress.totalBytes)}"
                                        DistroInstallStage.VERIFYING -> "Verifying SHA-256..."
                                        DistroInstallStage.FINALIZING -> "Finalizing image..."
                                        DistroInstallStage.ERROR -> progress.message
                                        DistroInstallStage.DONE -> "Ready"
                                    },
                                    color = if (progress.stage == DistroInstallStage.ERROR) ModernColors.Danger else ModernColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = "${progress.percent}%",
                                    color = barColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            }
                        } else if (cached && spec.fileName != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(ModernColors.Mint)
                                )
                                Text(
                                    text = "Installed • SHA-256 verified",
                                    color = ModernColors.Mint,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernWorkspaceNav(
    activeApp: DesktopApp,
    onSelect: (DesktopApp) -> Unit
) {
    val navItems = listOf(
        DesktopApp.MONITOR to "Monitor",
        DesktopApp.FILES to "Files",
        DesktopApp.DISTROS to "Distros",
        DesktopApp.QEMU_VNC to "VNC / VM"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ModernColors.TopBarBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        navItems.forEach { (app, label) ->
            val active = app == activeApp
            Surface(
                color = if (active) ModernColors.SurfaceElevated else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
                border = if (active) BorderStroke(1.dp, ModernColors.Border) else null,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(app) }
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) ModernColors.TextPrimary else ModernColors.TextSecondary
                    )
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return "0.0 MB"
    return String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
}

private fun parseTelemetryJson(raw: String?): ParsedTelemetry {
    if (raw.isNullOrBlank()) return ParsedTelemetry()
    return try {
        val obj = JSONObject(raw)
        val procsArr = obj.optJSONArray("processes")
        val procs = mutableListOf<String>()
        if (procsArr != null) {
            for (i in 0 until procsArr.length()) {
                procs.add(procsArr.optString(i))
            }
        }
        ParsedTelemetry(
            kernelRelease = obj.optString("kernelRelease", "7.3.8+"),
            arch = obj.optString("arch", "aarch64"),
            uptimeSeconds = obj.optInt("uptimeSeconds", 0),
            memTotalMb = obj.optInt("memTotalMb", 256),
            memUsedMb = obj.optInt("memUsedMb", 12),
            fb0Present = obj.optBoolean("fb0Present", true),
            distroName = obj.optString("distroName", "Base Linux 7.3"),
            processes = if (procs.isEmpty()) listOf("1 root /init") else procs
        )
    } catch (_: Throwable) {
        ParsedTelemetry()
    }
}

private fun parseDirectoryJson(raw: String?): List<ParsedFsEntry> {
    if (raw.isNullOrBlank()) {
        return listOf(
            ParsedFsEntry("proc", "/proc", true, 0),
            ParsedFsEntry("shared", "/shared", true, 0),
            ParsedFsEntry("etc", "/etc", true, 0)
        )
    }
    return try {
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("entries") ?: return emptyList()
        val list = mutableListOf<ParsedFsEntry>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            list.add(
                ParsedFsEntry(
                    name = item.optString("name"),
                    path = item.optString("path"),
                    isDir = item.optBoolean("isDir"),
                    sizeBytes = item.optLong("sizeBytes")
                )
            )
        }
        list
    } catch (_: Throwable) {
        emptyList()
    }
}
