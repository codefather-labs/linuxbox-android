package dev.linuxbox.android.vnc

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.linuxbox.android.qemu.VmArch
import dev.linuxbox.android.qemu.VmProfile
import dev.linuxbox.android.qemu.VmProfileRepository
import dev.linuxbox.android.ui.ModernColors
import java.io.File
import kotlin.concurrent.thread

@Composable
fun DesktopVmScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember {
        val file = File(context.filesDir, "vm-profiles.json")
        VmProfileRepository(file).also { r ->
            if (r.list().isEmpty()) {
                r.save(
                    VmProfile(
                        id = "alpine-xfce-arm64",
                        name = "Alpine XFCE Desktop",
                        arch = VmArch.AARCH64,
                        cpuCores = 2,
                        memoryMb = 1024,
                        vncDisplay = 1,
                        desktopPreset = "Alpine XFCE"
                    )
                )
                r.save(
                    VmProfile(
                        id = "debian-openbox-x86",
                        name = "Debian Openbox VM",
                        arch = VmArch.X86_64,
                        cpuCores = 2,
                        memoryMb = 1536,
                        vncDisplay = 2,
                        desktopPreset = "Debian Openbox"
                    )
                )
            }
        }
    }

    var profiles by remember { mutableStateOf(repo.list()) }
    var vncHost by remember { mutableStateOf("127.0.0.1") }
    var vncPortText by remember { mutableStateOf("5901") }
    var statusText by remember { mutableStateOf("Disconnected • Connect VNC or select a VM profile") }
    var connected by remember { mutableStateOf(false) }
    var frameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val client = remember { RfbClient() }

    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ModernColors.Bg),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "VNC / QEMU Virtual Machines",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = ModernColors.TextPrimary
        )

        Surface(
            color = ModernColors.Surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ModernColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = vncHost,
                        onValueChange = { vncHost = it },
                        label = { Text("Host", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = vncPortText,
                        onValueChange = { vncPortText = it.filter(Char::isDigit) },
                        label = { Text("Port", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                    Button(
                        onClick = {
                            if (connected) {
                                client.close()
                                connected = false
                                statusText = "Disconnected"
                            } else {
                                val port = vncPortText.toIntOrNull() ?: 5901
                                statusText = "Connecting to $vncHost:$port..."
                                thread(name = "vnc-client-loop", isDaemon = true) {
                                    try {
                                        val info = client.connect(vncHost, port)
                                        connected = true
                                        statusText = "Connected: ${info.desktopName} (${info.width}x${info.height})"
                                        val fb = client.requestAndReadFrame(incremental = false)
                                        frameBitmap = Bitmap.createBitmap(
                                            fb.pixels,
                                            fb.width,
                                            fb.height,
                                            Bitmap.Config.ARGB_8888
                                        )
                                    } catch (t: Throwable) {
                                        connected = false
                                        statusText = "VNC error: ${t.message}"
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (connected) ModernColors.Danger else ModernColors.Accent,
                            contentColor = Color.White
                        )
                    ) {
                        Text(if (connected) "Stop" else "Connect", fontSize = 12.sp)
                    }
                }
                Text(
                    text = statusText,
                    fontSize = 11.sp,
                    color = if (connected) ModernColors.Mint else ModernColors.TextSecondary
                )
            }
        }

        VncDesktopView(
            bitmap = frameBitmap,
            onTapPixel = { x, y ->
                if (connected) {
                    thread(isDaemon = true) {
                        try {
                            client.sendPointerEvent(1, x, y)
                            client.sendPointerEvent(0, x, y)
                        } catch (_: Throwable) {
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VM Profiles",
                fontWeight = FontWeight.Medium,
                color = ModernColors.TextSecondary,
                fontSize = 13.sp
            )
            OutlinedButton(
                onClick = {
                    val idx = profiles.size + 1
                    repo.save(
                        VmProfile(
                            name = "Linux VM #$idx",
                            arch = VmArch.AARCH64,
                            cpuCores = 2,
                            memoryMb = 1024,
                            vncDisplay = idx
                        )
                    )
                    profiles = repo.list()
                },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                border = BorderStroke(1.dp, ModernColors.Border)
            ) {
                Text("+ Add VM", color = ModernColors.TextPrimary, fontSize = 12.sp)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(profiles, key = { it.id }) { profile ->
                Surface(
                    color = ModernColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ModernColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = profile.name,
                                color = ModernColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "${profile.arch.name} • ${profile.cpuCores} vCPU • ${profile.memoryMb} MB • VNC :${profile.vncDisplay}",
                                fontFamily = FontFamily.Monospace,
                                color = ModernColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                vncPortText = profile.vncPort.toString()
                                statusText = "Selected '${profile.name}' (port ${profile.vncPort})"
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, ModernColors.Border)
                        ) {
                            Text("Use", color = ModernColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VncDesktopView(
    bitmap: Bitmap?,
    onTapPixel: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ModernColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, ModernColors.Border),
        modifier = modifier
    ) {
        if (bitmap == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "VNC Framebuffer Canvas (127.0.0.1:5901)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = ModernColors.TextMuted
                )
            }
        } else {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(bitmap) {
                        detectTapGestures { offset ->
                            val x = ((offset.x / size.width) * bitmap.width).toInt()
                                .coerceIn(0, bitmap.width - 1)
                            val y = ((offset.y / size.height) * bitmap.height).toInt()
                                .coerceIn(0, bitmap.height - 1)
                            onTapPixel(x, y)
                        }
                    }
            ) {
                drawImage(
                    image = imageBitmap,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt())
                )
            }
        }
    }
}
