package dev.linuxbox.android.qemu

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

data class QemuBundleManifest(
    val version: String,
    val arch: VmArch,
    val binaryName: String,
    val expectedSha256: String
)

object QemuRuntimeInstaller {
    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun installBinary(
        source: InputStream,
        targetDir: File,
        manifest: QemuBundleManifest
    ): File {
        require(manifest.binaryName.isNotBlank() && !manifest.binaryName.contains('/') && !manifest.binaryName.contains('\\')) {
            "Invalid binary name: ${manifest.binaryName}"
        }
        targetDir.mkdirs()
        val tempFile = File(targetDir, "${manifest.binaryName}.tmp")
        val finalFile = File(targetDir, manifest.binaryName)

        try {
            tempFile.outputStream().use { out ->
                source.copyTo(out)
            }
            val actualHash = computeSha256(tempFile)
            if (!actualHash.equals(manifest.expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                throw SecurityException(
                    "SHA-256 mismatch for ${manifest.binaryName}: expected=${manifest.expectedSha256}, actual=$actualHash"
                )
            }
            if (finalFile.exists()) finalFile.delete()
            check(tempFile.renameTo(finalFile)) { "Failed to move verified binary into place" }
            finalFile.setExecutable(true, true)
            return finalFile
        } catch (t: Throwable) {
            if (tempFile.exists()) tempFile.delete()
            throw t
        }
    }
}
