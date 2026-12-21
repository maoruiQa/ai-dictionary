package dev.aidict.speech

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException

/** 解压语音模型包（sherpa-onnx 发布的 .tar.bz2）。 */
object Archives {
    /**
     * 把 [archive] 解压到 [dest]：先解到同目录的临时文件夹，全部成功后再改名，
     * 中途失败不会留下半套模型。拒绝指向目标目录之外的条目（zip slip）和链接。
     * [include] 不为空时只解压其中列出的条目（路径用 "/" 分隔）。
     */
    fun extractTarBz2(archive: File, dest: File, include: Set<String>? = null, onProgress: (Long) -> Unit = {}) {
        val parent = dest.absoluteFile.parentFile ?: throw IOException("No parent for $dest")
        parent.mkdirs()
        val tmp = File(parent, dest.name + ".extracting")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val root = tmp.canonicalFile
        try {
            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream(), 1 shl 16))).use { tar ->
                var written = 0L
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (e.isSymbolicLink || e.isLink) continue
                    if (include != null && (e.isDirectory || e.name.removePrefix("./") !in include)) continue
                    val out = File(root, e.name).canonicalFile
                    if (out != root && !out.path.startsWith(root.path + File.separator)) throw IOException("Unsafe entry: ${e.name}")
                    if (e.isDirectory) { out.mkdirs(); continue }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { os ->
                        while (true) {
                            val n = tar.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            written += n
                        }
                    }
                    onProgress(written)
                }
            }
            include?.firstOrNull { !File(root, it).isFile }?.let { throw IOException("Missing in archive: $it") }
            dest.deleteRecursively()
            if (!tmp.renameTo(dest)) throw IOException("Cannot move $tmp to $dest")
        } catch (t: Throwable) {
            tmp.deleteRecursively()
            throw t
        }
    }
}
