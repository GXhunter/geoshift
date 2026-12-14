package app.geoshift.data

import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json

/** The limit applies to uncompressed UTF-8 bytes in both directions. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal object BackupStreams {
    const val LIMIT = 32 * 1024 * 1024
    private val codec = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private fun checkSize(size: Long) {
        if (size > LIMIT) fail("备份解压后超过 32 MiB，请分批导出。")
    }

    fun write(data: Backup.V3, output: OutputStream, gzip: Boolean = true) {
        val sink = if (gzip) GZIPOutputStream(output) else output
        sink.use {
            val bounded = object : OutputStream() {
                var count = 0L
                override fun write(b: Int) { checkSize(++count); sink.write(b) }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    count += len
                    checkSize(count)
                    sink.write(b, off, len)
                }
            }
            codec.encodeToStream(Backup.V3.serializer(), data, bounded)
        }
    }

    private fun source(raw: InputStream): InputStream {
        val stream = raw.buffered()
        stream.mark(2)
        val compressed = stream.read() == 31 && stream.read() == 139
        stream.reset()
        return object : FilterInputStream(if (compressed) GZIPInputStream(stream) else stream) {
            var count = 0L
            override fun read(): Int = super.read().also { if (it >= 0) checkSize(++count) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                if (it > 0) { count += it; checkSize(count) }
            }
        }
    }

    fun read(open: () -> InputStream): Backup.V3 {
        fun <T> consume(block: (InputStream) -> T): T = open().use { raw -> source(raw).use(block) }
        return try {
            val header = consume { codec.decodeFromStream(Backup.Header.serializer(), it) }
            when {
                header.version == 3 && header.format == "geoshift" -> consume {
                    val data = codec.decodeFromStream(Backup.V3.serializer(), it)
                    check(data.version == 3 && data.format == "geoshift")
                    data
                }
                header.version == 1 && header.format in listOf("geoshift", "portal-rebuild") -> consume {
                    val bytes = it.readBytesLimited(4 * 1024 * 1024)
                    Backup.legacy(String(bytes, Charsets.UTF_8))
                }
                else -> fail("不支持此备份版本。")
            }
        } catch (e: UserError) { throw e }
        catch (_: Exception) { fail("备份无法读取，请确认文件完整、格式正确。") }
    }

    private fun InputStream.readBytesLimited(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) fail("旧版备份超过 4 MiB。")
            out.write(buffer, 0, n)
        }
    }

    fun digest(input: InputStream): ByteArray = input.use {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16384)
        var total = 0L
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            total += n
            if (total > LIMIT + 65536L) fail("备份写入校验失败。")
            hash.update(buffer, 0, n)
        }
        hash.digest()
    }
}
