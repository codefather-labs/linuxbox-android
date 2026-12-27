package dev.linuxbox.android.qemu

import dev.linuxbox.android.debug.DebugCallbackClient
import java.io.File
import java.util.UUID

enum class VmArch(val qemuBinary: String) {
    AARCH64("qemu-system-aarch64"),
    X86_64("qemu-system-x86_64")
}

data class VmProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val arch: VmArch = VmArch.AARCH64,
    val cpuCores: Int = 2,
    val memoryMb: Int = 1024,
    val diskImagePath: String? = null,
    val kernelPath: String? = null,
    val initrdPath: String? = null,
    val isoPath: String? = null,
    val vncDisplay: Int = 1,
    val desktopPreset: String = "Alpine XFCE"
) {
    val vncPort: Int get() = 5900 + vncDisplay
}

class VmProfileRepository(
    private val storageFile: File,
    private val callbackEmitter: (String, String) -> Unit = { label, text ->
        DebugCallbackClient.emit(label, text)
    }
) {
    private val profiles = linkedMapOf<String, VmProfile>()

    init {
        loadFromDisk()
    }

    fun list(): List<VmProfile> = synchronized(profiles) { profiles.values.toList() }

    fun get(id: String): VmProfile? = synchronized(profiles) { profiles[id] }

    fun save(profile: VmProfile): VmProfile {
        require(profile.name.isNotBlank()) { "VM profile name must not be blank" }
        require(profile.cpuCores in 1..8) { "cpuCores must be 1..8" }
        require(profile.memoryMb in 256..4096) { "memoryMb must be 256..4096" }
        require(profile.vncDisplay in 0..99) { "vncDisplay must be 0..99" }

        synchronized(profiles) {
            profiles[profile.id] = profile
            persistToDisk()
        }
        callbackEmitter(
            "qemu:profile-saved",
            "Saved VM profile '${profile.name}' (${profile.arch.name}, ${profile.memoryMb}MB, VNC :${profile.vncDisplay})"
        )
        return profile
    }

    fun delete(id: String): Boolean {
        val removed = synchronized(profiles) {
            val res = profiles.remove(id) != null
            if (res) persistToDisk()
            res
        }
        return removed
    }

    private fun persistToDisk() {
        storageFile.parentFile?.mkdirs()
        val lines = profiles.values.map { serializeProfile(it) }
        storageFile.writeText(lines.joinToString(prefix = "[\n", postfix = "\n]\n", separator = ",\n"))
    }

    private fun loadFromDisk() {
        if (!storageFile.exists()) return
        val content = storageFile.readText().trim()
        if (content.isEmpty() || content == "[]") return
        val objectRegex = Regex("\\{[^{}]*\\}")
        objectRegex.findAll(content).forEach { match ->
            val p = deserializeProfile(match.value)
            if (p != null) profiles[p.id] = p
        }
    }

    private fun serializeProfile(p: VmProfile): String {
        fun field(k: String, v: String?) =
            if (v == null) "\"$k\":null" else "\"$k\":${DebugCallbackClient.jsonEscape(v)}"

        return listOf(
            field("id", p.id),
            field("name", p.name),
            field("arch", p.arch.name),
            "\"cpuCores\":${p.cpuCores}",
            "\"memoryMb\":${p.memoryMb}",
            field("diskImagePath", p.diskImagePath),
            field("kernelPath", p.kernelPath),
            field("initrdPath", p.initrdPath),
            field("isoPath", p.isoPath),
            "\"vncDisplay\":${p.vncDisplay}",
            field("desktopPreset", p.desktopPreset)
        ).joinToString(prefix = "  {", postfix = "}", separator = ",")
    }

    private fun deserializeProfile(obj: String): VmProfile? {
        fun strField(key: String): String? {
            val regex = Regex("\"$key\":(\"((?:\\\\.|[^\"\\\\])*)\"|null)")
            val m = regex.find(obj) ?: return null
            if (m.groupValues[1] == "null") return null
            return unescapeJson(m.groupValues[2])
        }

        fun intField(key: String, default: Int): Int {
            val regex = Regex("\"$key\":(\\d+)")
            return regex.find(obj)?.groupValues?.get(1)?.toIntOrNull() ?: default
        }

        val id = strField("id") ?: return null
        val name = strField("name") ?: return null
        val archName = strField("arch") ?: VmArch.AARCH64.name
        val arch = VmArch.entries.firstOrNull { it.name == archName } ?: VmArch.AARCH64
        return VmProfile(
            id = id,
            name = name,
            arch = arch,
            cpuCores = intField("cpuCores", 2),
            memoryMb = intField("memoryMb", 1024),
            diskImagePath = strField("diskImagePath"),
            kernelPath = strField("kernelPath"),
            initrdPath = strField("initrdPath"),
            isoPath = strField("isoPath"),
            vncDisplay = intField("vncDisplay", 1),
            desktopPreset = strField("desktopPreset") ?: "Alpine XFCE"
        )
    }

    private fun unescapeJson(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[++i]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(next)
                }
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString()
    }
}
