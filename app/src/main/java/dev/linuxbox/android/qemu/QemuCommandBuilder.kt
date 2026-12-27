package dev.linuxbox.android.qemu

import java.io.File

object QemuCommandBuilder {
    const val MIN_MEMORY_MB = 256
    const val MAX_MEMORY_MB = 4096
    const val MIN_CORES = 1
    const val MAX_CORES = 8

    fun build(qemuExecutable: File, profile: VmProfile): List<String> {
        require(profile.memoryMb in MIN_MEMORY_MB..MAX_MEMORY_MB) {
            "RAM must be in $MIN_MEMORY_MB..$MAX_MEMORY_MB MB"
        }
        require(profile.cpuCores in MIN_CORES..MAX_CORES) {
            "CPU cores must be in $MIN_CORES..$MAX_CORES"
        }
        require(profile.vncDisplay in 0..99) {
            "VNC display must be in 0..99"
        }

        val args = mutableListOf<String>()
        args += validatePath(qemuExecutable.path)

        when (profile.arch) {
            VmArch.AARCH64 -> {
                args += listOf("-machine", "virt")
                args += listOf("-cpu", "cortex-a57")
                args += listOf("-device", "virtio-gpu-pci")
            }
            VmArch.X86_64 -> {
                args += listOf("-machine", "q35")
                args += listOf("-cpu", "max")
                args += listOf("-vga", "std")
            }
        }

        args += listOf("-m", profile.memoryMb.toString())
        args += listOf("-smp", profile.cpuCores.toString())
        args += listOf("-display", "none")
        args += listOf("-vnc", "127.0.0.1:${profile.vncDisplay}")
        args += listOf("-device", "qemu-xhci")
        args += listOf("-device", "usb-kbd")
        args += listOf("-device", "usb-tablet")
        args += listOf("-nic", "user,model=virtio-net-pci")

        profile.diskImagePath?.takeIf { it.isNotBlank() }?.let { disk ->
            args += listOf("-drive", "file=${validatePath(disk)},if=virtio,format=qcow2")
        }
        profile.kernelPath?.takeIf { it.isNotBlank() }?.let { kernel ->
            args += listOf("-kernel", validatePath(kernel))
        }
        profile.initrdPath?.takeIf { it.isNotBlank() }?.let { initrd ->
            args += listOf("-initrd", validatePath(initrd))
        }
        profile.isoPath?.takeIf { it.isNotBlank() }?.let { iso ->
            args += listOf("-cdrom", validatePath(iso))
        }

        return args
    }

    private fun validatePath(path: String): String {
        require(!path.contains('\u0000')) { "Path contains NUL byte" }
        return path
    }
}
