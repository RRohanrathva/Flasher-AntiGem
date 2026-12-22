package ai.antigem.flasher

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * Native Android USB-OTG Fastboot & ADB/Sideload transport.
 * Works directly over UsbManager without requiring Termux:API or termux-adb.
 */
object FlasherUsbProtocol {

    private const val SPARSE_MAGIC = 0xED26FF3Au.toInt()
    private const val SPARSE_HEADER_SIZE = 28
    private const val CHUNK_HEADER_SIZE = 12
    private const val CHUNK_TYPE_RAW = 0xCAC1
    private const val CHUNK_TYPE_FILL = 0xCAC2
    private const val CHUNK_TYPE_DONT_CARE = 0xCAC3
    private const val CHUNK_TYPE_CRC32 = 0xCAC4

    fun findFastbootDevice(um: UsbManager): UsbDevice? =
        um.deviceList.values.firstOrNull { dev ->
            hasInterface(dev, 0xFF, 0x42, 0x03)
        }

    fun findAdbDevice(um: UsbManager): UsbDevice? =
        um.deviceList.values.firstOrNull { dev ->
            hasInterface(dev, 0xFF, 0x42, 0x01)
        }

    private fun hasInterface(dev: UsbDevice, cls: Int, sub: Int, proto: Int): Boolean {
        for (i in 0 until dev.interfaceCount) {
            val intf = dev.getInterface(i)
            if (intf.interfaceClass == cls && intf.interfaceSubclass == sub && intf.interfaceProtocol == proto) {
                return true
            }
        }
        return false
    }

    // =========================================================================
    // Fastboot USB Client (with Android Sparse Image chunking for super.img)
    // =========================================================================
    class FastbootClient private constructor(
        private val conn: UsbDeviceConnection,
        private val intf: UsbInterface,
        private val epOut: UsbEndpoint,
        private val epIn: UsbEndpoint
    ) : Closeable {

        data class Resp(val ok: Boolean, val payload: String, val info: List<String> = emptyList())

        companion object {
            fun open(um: UsbManager, dev: UsbDevice): FastbootClient? {
                if (!um.hasPermission(dev)) return null
                for (i in 0 until dev.interfaceCount) {
                    val intf = dev.getInterface(i)
                    if (intf.interfaceClass == 0xFF && intf.interfaceSubclass == 0x42 && intf.interfaceProtocol == 0x03) {
                        var out: UsbEndpoint? = null
                        var inp: UsbEndpoint? = null
                        for (j in 0 until intf.endpointCount) {
                            val ep = intf.getEndpoint(j)
                            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                                if (ep.direction == UsbConstants.USB_DIR_OUT) out = ep
                                if (ep.direction == UsbConstants.USB_DIR_IN) inp = ep
                            }
                        }
                        if (out != null && inp != null) {
                            val c = um.openDevice(dev) ?: return null
                            if (!c.claimInterface(intf, true)) { c.close(); return null }
                            return FastbootClient(c, intf, out, inp)
                        }
                    }
                }
                return null
            }
        }

        fun command(cmd: String, timeoutMs: Int = 15_000): Resp {
            val b = cmd.toByteArray(StandardCharsets.US_ASCII)
            if (conn.bulkTransfer(epOut, b, b.size, timeoutMs) < 0) {
                return Resp(false, "USB write failed: $cmd")
            }
            return readStatus(timeoutMs)
        }

        fun getVar(name: String): String? = command("getvar:$name", 4000).let { if (it.ok) it.payload else null }

        fun flashImageFile(
            partition: String,
            file: File,
            onLog: (String) -> Unit,
            onProgress: (Float) -> Unit
        ): Resp {
            if (!file.exists() || file.length() <= 0L) {
                return Resp(false, "File missing or empty: ${file.name}")
            }
            val maxDl = getVar("max-download-size")?.let { parseHexOrDec(it) }?.coerceIn(16L * 1024 * 1024, 256L * 1024 * 1024)
                ?: (128L * 1024 * 1024)

            if (file.length() <= maxDl) {
                return streamSingleDownload(partition, file, onLog, onProgress)
            }

            // Large file (> max-download-size): check if Android Sparse Image and chunk!
            val magicBuf = ByteArray(SPARSE_HEADER_SIZE)
            RandomAccessFile(file, "r").use { raf ->
                if (raf.read(magicBuf) == SPARSE_HEADER_SIZE) {
                    val hdr = ByteBuffer.wrap(magicBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val magic = hdr.int
                    if (magic == SPARSE_MAGIC) {
                        onLog("Sparse image detected (${file.length() / (1024 * 1024)} MB). Streaming chunks (max ${maxDl / (1024 * 1024)} MB)...")
                        return streamSparseInChunks(partition, file, maxDl, onLog, onProgress)
                    }
                }
            }
            return Resp(false, "Raw image (${file.length() / (1024 * 1024)} MB) exceeds bootloader max-download-size (${maxDl / (1024 * 1024)} MB).")
        }

        private fun streamSingleDownload(
            partition: String,
            file: File,
            onLog: (String) -> Unit,
            onProgress: (Float) -> Unit
        ): Resp {
            val total = file.length()
            val dlCmd = "download:${total.toString(16).padStart(8, '0')}"
            if (conn.bulkTransfer(epOut, dlCmd.toByteArray(StandardCharsets.US_ASCII), dlCmd.length, 10_000) < 0) {
                return Resp(false, "USB write failed for $dlCmd")
            }
            val dataPkt = readPacket(15_000)
            if (!dataPkt.startsWith("DATA")) return Resp(false, "Device rejected download: $dataPkt")

            val buf = ByteArray(64 * 1024)
            var sent = 0L
            FileInputStream(file).use { fis ->
                while (true) {
                    val r = fis.read(buf)
                    if (r <= 0) break
                    val w = conn.bulkTransfer(epOut, buf, r, 30_000)
                    if (w < 0) return Resp(false, "USB transfer failed at $sent / $total bytes")
                    sent += w
                    onProgress((sent.toFloat() / total.toFloat()) * 0.85f)
                }
            }
            val dlStatus = readStatus(30_000)
            if (!dlStatus.ok) return dlStatus

            onLog("Writing $partition...")
            val flashResp = command("flash:$partition", 120_000)
            flashResp.info.forEach { onLog("(bootloader) $it") }
            if (flashResp.ok) onProgress(1f)
            return flashResp
        }

        private fun streamSparseInChunks(
            partition: String,
            file: File,
            maxChunkBytes: Long,
            onLog: (String) -> Unit,
            onProgress: (Float) -> Unit
        ): Resp {
            RandomAccessFile(file, "r").use { raf ->
                val fileHdrBytes = ByteArray(SPARSE_HEADER_SIZE)
                raf.readFully(fileHdrBytes)
                val fh = ByteBuffer.wrap(fileHdrBytes).order(ByteOrder.LITTLE_ENDIAN)
                fh.int // magic
                val major = fh.short.toInt() and 0xFFFF
                val minor = fh.short.toInt() and 0xFFFF
                val fileHdrSz = fh.short.toInt() and 0xFFFF
                val chunkHdrSz = fh.short.toInt() and 0xFFFF
                val blkSz = fh.int.toLong() and 0xFFFFFFFFL
                val totalBlks = fh.int.toLong() and 0xFFFFFFFFL
                val totalChunks = fh.int

                if (fileHdrSz > SPARSE_HEADER_SIZE) raf.skipBytes(fileHdrSz - SPARSE_HEADER_SIZE)

                // Collect chunk descriptors first (fast sequential header scan)
                data class ChunkMeta(val type: Int, val outBlks: Long, val payloadOffset: Long, val payloadLen: Long, val fillVal: Int)
                val chunks = ArrayList<ChunkMeta>(totalChunks)
                val chBuf = ByteArray(CHUNK_HEADER_SIZE)
                for (i in 0 until totalChunks) {
                    raf.readFully(chBuf)
                    val cb = ByteBuffer.wrap(chBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val cType = cb.short.toInt() and 0xFFFF
                    cb.short // reserved
                    val outBlks = cb.int.toLong() and 0xFFFFFFFFL
                    val totalSz = cb.int.toLong() and 0xFFFFFFFFL
                    if (chunkHdrSz > CHUNK_HEADER_SIZE) raf.skipBytes(chunkHdrSz - CHUNK_HEADER_SIZE)
                    val payloadLen = (totalSz - chunkHdrSz).coerceAtLeast(0L)
                    val payloadOffset = raf.filePointer
                    val fillVal = if (cType == CHUNK_TYPE_FILL && payloadLen >= 4) {
                        val fb = ByteArray(4); raf.readFully(fb)
                        if (payloadLen > 4) raf.skipBytes((payloadLen - 4).toInt())
                        ByteBuffer.wrap(fb).order(ByteOrder.LITTLE_ENDIAN).int
                    } else {
                        if (payloadLen > 0) raf.seek(payloadOffset + payloadLen)
                        0
                    }
                    chunks += ChunkMeta(cType, outBlks, payloadOffset, payloadLen, fillVal)
                }

                // Stream groups of sparse chunks bounded by maxChunkBytes
                var idx = 0
                var partNum = 0
                val safeBudget = (maxChunkBytes - 1024 * 1024).coerceAtLeast(4 * 1024 * 1024)
                var currentOutBlkOffset = 0L

                while (idx < chunks.size) {
                    partNum++
                    val group = mutableListOf<ChunkMeta>()
                    var groupPayload = 0L
                    var groupOutBlks = 0L
                    while (idx < chunks.size) {
                        val c = chunks[idx]
                        val needed = CHUNK_HEADER_SIZE.toLong() + c.payloadLen
                        if (group.isNotEmpty() && groupPayload + needed > safeBudget) break
                        group += c
                        groupPayload += needed
                        groupOutBlks += c.outBlks
                        idx++
                    }

                    val leadSkipChunks = if (currentOutBlkOffset > 0L) 1 else 0
                    val trailingSkipBlks = (totalBlks - (currentOutBlkOffset + groupOutBlks)).coerceAtLeast(0L)
                    val tailSkipChunks = if (trailingSkipBlks > 0L) 1 else 0
                    val chunkCountInSub = leadSkipChunks + group.size + tailSkipChunks
                    val subSize = SPARSE_HEADER_SIZE.toLong() +
                        (leadSkipChunks * CHUNK_HEADER_SIZE.toLong()) +
                        groupPayload +
                        (tailSkipChunks * CHUNK_HEADER_SIZE.toLong())

                    onLog("Sparse chunk #$partNum (${subSize / (1024 * 1024)} MB, ${group.size} blocks)...")
                    val dlCmd = "download:${subSize.toString(16).padStart(8, '0')}"
                    if (conn.bulkTransfer(epOut, dlCmd.toByteArray(StandardCharsets.US_ASCII), dlCmd.length, 10_000) < 0) {
                        return Resp(false, "USB write failed on sparse chunk #$partNum")
                    }
                    val dp = readPacket(15_000)
                    if (!dp.startsWith("DATA")) return Resp(false, "Device rejected sparse chunk #$partNum: $dp")

                    // Build sub-sparse header
                    val subHdr = ByteBuffer.allocate(SPARSE_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
                        putInt(SPARSE_MAGIC)
                        putShort(major.toShort())
                        putShort(minor.toShort())
                        putShort(SPARSE_HEADER_SIZE.toShort())
                        putShort(CHUNK_HEADER_SIZE.toShort())
                        putInt(blkSz.toInt())
                        putInt(totalBlks.toInt())
                        putInt(chunkCountInSub)
                        putInt(0)
                    }.array()
                    if (conn.bulkTransfer(epOut, subHdr, subHdr.size, 10_000) < 0) return Resp(false, "Header write error")

                    if (leadSkipChunks == 1) {
                        val skipHdr = sparseChunkHeader(CHUNK_TYPE_DONT_CARE, currentOutBlkOffset.toInt(), CHUNK_HEADER_SIZE)
                        if (conn.bulkTransfer(epOut, skipHdr, skipHdr.size, 10_000) < 0) return Resp(false, "Skip chunk error")
                    }

                    val ioBuf = ByteArray(64 * 1024)
                    for (c in group) {
                        val chBytes = sparseChunkHeader(c.type, c.outBlks.toInt(), CHUNK_HEADER_SIZE + c.payloadLen.toInt())
                        if (conn.bulkTransfer(epOut, chBytes, chBytes.size, 10_000) < 0) return Resp(false, "Chunk header write error")
                        if (c.payloadLen > 0) {
                            raf.seek(c.payloadOffset)
                            var rem = c.payloadLen
                            while (rem > 0) {
                                val toRead = minOf(rem, ioBuf.size.toLong()).toInt()
                                raf.readFully(ioBuf, 0, toRead)
                                if (conn.bulkTransfer(epOut, ioBuf, toRead, 30_000) < 0) return Resp(false, "Chunk payload write error")
                                rem -= toRead
                            }
                        }
                    }

                    if (tailSkipChunks == 1) {
                        val tailHdr = sparseChunkHeader(CHUNK_TYPE_DONT_CARE, trailingSkipBlks.toInt(), CHUNK_HEADER_SIZE)
                        if (conn.bulkTransfer(epOut, tailHdr, tailHdr.size, 10_000) < 0) return Resp(false, "Tail skip error")
                    }

                    val dlSt = readStatus(30_000)
                    if (!dlSt.ok) return dlSt
                    val flSt = command("flash:$partition", 180_000)
                    if (!flSt.ok) return flSt

                    currentOutBlkOffset += groupOutBlks
                    onProgress((idx.toFloat() / chunks.size.toFloat()).coerceIn(0f, 1f))
                }
            }
            return Resp(true, "Flashed sparse $partition OK")
        }

        private fun sparseChunkHeader(type: Int, outBlks: Int, totalSz: Int): ByteArray =
            ByteBuffer.allocate(CHUNK_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(type.toShort())
                putShort(0)
                putInt(outBlks)
                putInt(totalSz)
            }.array()

        private fun readPacket(timeoutMs: Int): String {
            val buf = ByteArray(256)
            val n = conn.bulkTransfer(epIn, buf, buf.size, timeoutMs)
            return if (n <= 0) "FAILTimeout" else String(buf, 0, n, StandardCharsets.US_ASCII)
        }

        private fun readStatus(timeoutMs: Int): Resp {
            val info = mutableListOf<String>()
            val buf = ByteArray(256)
            repeat(64) {
                val n = conn.bulkTransfer(epIn, buf, buf.size, timeoutMs)
                if (n <= 0) return Resp(false, "Fastboot timeout", info)
                val p = String(buf, 0, n, StandardCharsets.US_ASCII)
                when {
                    p.startsWith("INFO") -> info += p.removePrefix("INFO")
                    p.startsWith("OKAY") -> return Resp(true, p.removePrefix("OKAY"), info)
                    p.startsWith("FAIL") -> return Resp(false, p.removePrefix("FAIL"), info)
                    else -> return Resp(true, p, info)
                }
            }
            return Resp(false, "Too many INFO packets", info)
        }

        private fun parseHexOrDec(s: String): Long? {
            val clean = s.trim().lowercase()
            return if (clean.startsWith("0x")) clean.removePrefix("0x").toLongOrNull(16) else clean.toLongOrNull()
        }

        override fun close() {
            runCatching { conn.releaseInterface(intf) }
            runCatching { conn.close() }
        }
    }

    // =========================================================================
    // Native USB ADB & Sideload Client (works directly without termux-adb!)
    // =========================================================================
    class AdbClient private constructor(
        private val conn: UsbDeviceConnection,
        private val intf: UsbInterface,
        private val epOut: UsbEndpoint,
        private val epIn: UsbEndpoint,
        private val keyDir: File
    ) : Closeable {

        private var maxData = 4096
        private var nextLocalId = 1

        companion object {
            private const val A_SYNC = 0x434e5953
            private const val A_CNXN = 0x4e584e43
            private const val A_AUTH = 0x48545541
            private const val A_OPEN = 0x4e45504f
            private const val A_OKAY = 0x59414b4f
            private const val A_CLSE = 0x45534c43
            private const val A_WRTE = 0x45545257
            private const val ADB_VERSION = 0x01000000
            private const val AUTH_TOKEN = 1
            private const val AUTH_SIGNATURE = 2
            private const val AUTH_RSAPUBLICKEY = 3

            fun open(um: UsbManager, dev: UsbDevice, keyDir: File): AdbClient? {
                if (!um.hasPermission(dev)) return null
                for (i in 0 until dev.interfaceCount) {
                    val intf = dev.getInterface(i)
                    if (intf.interfaceClass == 0xFF && intf.interfaceSubclass == 0x42 && intf.interfaceProtocol == 0x01) {
                        var out: UsbEndpoint? = null
                        var inp: UsbEndpoint? = null
                        for (j in 0 until intf.endpointCount) {
                            val ep = intf.getEndpoint(j)
                            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                                if (ep.direction == UsbConstants.USB_DIR_OUT) out = ep
                                if (ep.direction == UsbConstants.USB_DIR_IN) inp = ep
                            }
                        }
                        if (out != null && inp != null) {
                            val c = um.openDevice(dev) ?: return null
                            if (!c.claimInterface(intf, true)) { c.close(); return null }
                            val client = AdbClient(c, intf, out, inp, keyDir)
                            if (!client.connect()) { client.close(); return null }
                            return client
                        }
                    }
                }
                return null
            }
        }

        private data class AdbPacket(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

        private var banner: String = ""

        fun deviceModeLabel(): String = when {
            banner.startsWith("sideload") -> "sideload"
            banner.startsWith("recovery") -> "recovery"
            banner.startsWith("device") -> "device"
            else -> "adb"
        }

        private fun connect(): Boolean {
            val hostBanner = "host::features=shell_v2,cmd\u0000".toByteArray(StandardCharsets.UTF_8)
            sendPacket(A_CNXN, ADB_VERSION, 256 * 1024, hostBanner)
            var sentSig = false
            repeat(6) {
                val pkt = readPacket(8000) ?: return false
                when (pkt.cmd) {
                    A_CNXN -> {
                        maxData = pkt.arg1.coerceIn(4096, 256 * 1024)
                        banner = String(pkt.data, StandardCharsets.UTF_8).trimEnd('\u0000')
                        return true
                    }
                    A_AUTH -> {
                        if (pkt.arg0 == AUTH_TOKEN) {
                            val kp = loadOrCreateKeyPair(keyDir)
                            if (!sentSig) {
                                sentSig = true
                                val sig = signToken(kp.private, pkt.data)
                                sendPacket(A_AUTH, AUTH_SIGNATURE, 0, sig)
                            } else {
                                val pub = encodeAdbPubKey(kp.public as RSAPublicKey, "flasher@android")
                                sendPacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pub)
                            }
                        }
                    }
                }
            }
            return false
        }

        fun runShell(shellCmd: String): Pair<Boolean, String> {
            val localId = nextLocalId++
            val svc = "shell:$shellCmd\u0000".toByteArray(StandardCharsets.UTF_8)
            sendPacket(A_OPEN, localId, 0, svc)
            val sb = ByteArrayOutputStream()
            var remoteId = 0
            while (true) {
                val p = readPacket(15_000) ?: break
                if (p.arg1 != localId && p.cmd != A_SYNC) continue
                when (p.cmd) {
                    A_OKAY -> remoteId = p.arg0
                    A_WRTE -> {
                        sb.write(p.data)
                        sendPacket(A_OKAY, localId, remoteId, ByteArray(0))
                    }
                    A_CLSE -> {
                        sendPacket(A_CLSE, localId, remoteId, ByteArray(0))
                        return true to sb.toString("UTF-8")
                    }
                }
            }
            return false to sb.toString("UTF-8")
        }

        fun sideloadFile(
            file: File,
            onLog: (String) -> Unit,
            onProgress: (Float) -> Unit
        ): Pair<Boolean, String> {
            val size = file.length()
            val localId = nextLocalId++
            val svc = "sideload-host:$size:65536\u0000".toByteArray(StandardCharsets.UTF_8)
            sendPacket(A_OPEN, localId, 0, svc)

            var remoteId = 0
            RandomAccessFile(file, "r").use { raf ->
                val chunkBuf = ByteArray(65536)
                while (true) {
                    val p = readPacket(120_000) ?: return false to "USB ADB sideload timeout"
                    when (p.cmd) {
                        A_OKAY -> {
                            remoteId = p.arg0
                            if (raf.filePointer >= size) {
                                sendPacket(A_CLSE, localId, remoteId, ByteArray(0))
                                onProgress(1f)
                                return true to "Sideload stream completed"
                            }
                        }
                        A_WRTE -> {
                            val req = String(p.data, StandardCharsets.US_ASCII).trim()
                            sendPacket(A_OKAY, localId, remoteId, ByteArray(0))
                            when {
                                req == "DONEDONE" -> {
                                    sendPacket(A_CLSE, localId, remoteId, ByteArray(0))
                                    onProgress(1f)
                                    return true to "Total xfer: 1.00x (DONE)"
                                }
                                req == "FAILFAIL" -> {
                                    return false to "Target recovery reported FAILFAIL"
                                }
                                req.toLongOrNull() != null -> {
                                    val blockIdx = req.toLong()
                                    val offset = blockIdx * 65536L
                                    if (offset < size) {
                                        raf.seek(offset)
                                        val toRead = minOf(65536L, size - offset).toInt()
                                        raf.readFully(chunkBuf, 0, toRead)
                                        sendInChunks(localId, remoteId, chunkBuf, toRead)
                                        onProgress((offset.toFloat() / size.toFloat()).coerceIn(0f, 0.99f))
                                    }
                                }
                            }
                        }
                        A_CLSE -> {
                            sendPacket(A_CLSE, localId, remoteId, ByteArray(0))
                            return true to "Sideload closed by target recovery"
                        }
                    }
                }
            }
        }

        private fun sendInChunks(localId: Int, remoteId: Int, data: ByteArray, length: Int) {
            var off = 0
            while (off < length) {
                val n = minOf(maxData, length - off)
                sendPacket(A_WRTE, localId, remoteId, data.copyOfRange(off, off + n))
                off += n
            }
        }

        private fun sendPacket(cmd: Int, arg0: Int, arg1: Int, data: ByteArray) {
            var sum = 0
            for (b in data) sum += (b.toInt() and 0xFF)
            val hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(cmd)
                putInt(arg0)
                putInt(arg1)
                putInt(data.size)
                putInt(sum)
                putInt(cmd xor -1)
            }.array()
            conn.bulkTransfer(epOut, hdr, hdr.size, 10_000)
            if (data.isNotEmpty()) conn.bulkTransfer(epOut, data, data.size, 20_000)
        }

        private fun readPacket(timeoutMs: Int): AdbPacket? {
            val hdr = ByteArray(24)
            val n = conn.bulkTransfer(epIn, hdr, 24, timeoutMs)
            if (n < 24) return null
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = bb.int; val a0 = bb.int; val a1 = bb.int; val len = bb.int
            val data = if (len > 0) {
                val out = ByteArray(len)
                var read = 0
                while (read < len) {
                    val r = conn.bulkTransfer(epIn, out, read, len - read, timeoutMs)
                    if (r <= 0) break
                    read += r
                }
                out
            } else ByteArray(0)
            return AdbPacket(cmd, a0, a1, data)
        }

        private fun loadOrCreateKeyPair(dir: File): KeyPair {
            dir.mkdirs()
            val privF = File(dir, "adbkey.pkcs8")
            val pubF = File(dir, "adbkey.x509")
            if (privF.exists() && pubF.exists()) {
                val kf = java.security.KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privF.readBytes()))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubF.readBytes()))
                return KeyPair(pub, priv)
            }
            val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            val kp = kpg.generateKeyPair()
            privF.writeBytes(kp.private.encoded)
            pubF.writeBytes(kp.public.encoded)
            return kp
        }

        private fun signToken(priv: PrivateKey, token: ByteArray): ByteArray {
            val sig = Signature.getInstance("SHA1withRSA")
            sig.initSign(priv)
            sig.update(token)
            return sig.sign()
        }

        private fun encodeAdbPubKey(pub: RSAPublicKey, comment: String): ByteArray {
            // Standard Android ADB RSA public key wire format
            val encoded = pub.encoded
            val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
            return "$b64 $comment\u0000".toByteArray(StandardCharsets.US_ASCII)
        }

        override fun close() {
            runCatching { conn.releaseInterface(intf) }
            runCatching { conn.close() }
        }
    }
}
