package dev.saftman.realfit

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.CCMBlockCipher
import org.bouncycastle.crypto.params.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val AUTH = 0x19
private const val DATA = 0x1b
private const val CONTROL = 0x10

fun finalWeight(bytes: ByteArray, now: Long): Weight? {
    for (i in 1 until bytes.size) {
        if (bytes[i] != 0xa0.toByte()) continue
        val end = i + 1 + (bytes[i-1].toInt() and 255)
        if (end > bytes.size) continue
        val parts = bytes.decodeToString(i+1, end).split(',')
        if (parts.size != 5 || parts.any { it.toLongOrNull() == null }) continue
        val mass = parts[2].toIntOrNull() ?: continue
        val epoch = parts.last().toLong()
        if (mass in 1..29999 && epoch in 1577836800L..(now/1000+86400))
            return Weight(epoch * 1000, mass, now)
    }
    return null
}

private fun sign(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key, algorithm))
    doFinal(data)
}

fun openRecord(key: ByteArray, iv: ByteArray, packet: ByteArray): ByteArray {
    require(packet.size >= 7)
    val nonce = iv + ByteArray(4) + packet.copyOf(2) + ByteArray(2)
    val cipher = CCMBlockCipher.newInstance(AESEngine.newInstance())
    cipher.init(false, AEADParameters(KeyParameter(key), 32, nonce))
    val out = ByteArray(cipher.getOutputSize(packet.size - 2))
    val offset = cipher.processBytes(packet, 2, packet.size - 2, out, 0)
    cipher.doFinal(out, offset)
    return out
}

class Scale(private val link: Link) {
    private suspend fun expect(id: Int, vararg bytes: Byte) {
        val p = link.next()
        check(p.id == id && bytes.contentEquals(p.bytes))
    }

    private suspend fun transmit(type: Byte, body: ByteArray) {
        val frames = body.asList().chunked(link.mtu - 5)
        link.send(AUTH, byteArrayOf(0,0,0,type,frames.size.toByte(),0))
        expect(AUTH,0,0,1,1)
        frames.forEachIndexed { index, frame ->
            link.send(AUTH, byteArrayOf((index+1).toByte(),0) + frame.toByteArray())
        }
        expect(AUTH,0,0,1,0)
    }

    private suspend fun block(id: Int, type: Int? = null): ByteArray {
        val p = link.next(if (id == DATA) 90000 else 15000)
        val a = p.bytes
        require(p.id == id && a.size >= 4 && a[0].toInt() == 0 && a[1].toInt() == 0)
        require(type == null || a[3].toInt() == type)
        if (a[2].toInt() == 2) {
            link.send(id, byteArrayOf(0,0,3,0))
            return a.copyOfRange(4,a.size)
        }
        require(a[2].toInt() == 0 && a.size == 6 && a[5].toInt() == 0 && a[4].toInt() in 1..64)
        link.send(id, byteArrayOf(0,0,1,1))
        var bytes = byteArrayOf()
        for (i in 1..a[4].toInt()) {
            val part = link.next()
            val b = part.bytes
            require(part.id == id && b.size > 2 && b[0].toInt() == i && b[1].toInt() == 0)
            bytes += b.copyOfRange(2,b.size)
        }
        link.send(id, byteArrayOf(0,0,1,0))
        return bytes
    }

    suspend fun weigh(token: ByteArray, ready: () -> Unit): Weight {
        require(token.size == 12)
        val local = ByteArray(16).also { SecureRandom().nextBytes(it) }
        link.send(CONTROL, byteArrayOf(0x24,0,0,0))
        transmit(11, local)
        val remote = block(AUTH,13)
        require(remote.size == 16)
        val keys = ByteArray(64)
        HKDFBytesGenerator(SHA256Digest()).apply {
            init(HKDFParameters(token, local + remote, "mible-login-info".toByteArray()))
            generateBytes(keys,0,64)
        }
        val key = keys.copyOf(16)
        if (!MessageDigest.isEqual(sign(key, remote + local), block(AUTH,12)))
            throw SecurityException("Device authentication failed")
        transmit(10, sign(keys.copyOfRange(16,32), local + remote))
        expect(CONTROL,0x21,0,0,0)
        ready()
        while (true) {
            val payload = openRecord(key, keys.copyOfRange(32,36), block(DATA))
            finalWeight(payload, System.currentTimeMillis())?.let { return it }
        }
    }
}
