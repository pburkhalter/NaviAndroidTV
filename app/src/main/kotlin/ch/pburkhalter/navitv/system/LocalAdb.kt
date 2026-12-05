package ch.pburkhalter.navitv.system

import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * The box's adbd refused Navi's key (or nobody allowed it on the TV in time): the shell authorization is gone. Thrown
 * only from the AUTH phase; a slow command or a closed port are plain [IOException]s.
 */
class AdbAuthException(message: String) : IOException(message)

/**
 * Minimal ADB client for the box's own adbd (127.0.0.1:5555), so the launcher can run the few shell commands that
 * need shell privileges (e.g. `cmd hdmi_control onetouchplay`). Authenticates with its own RSA key; the first
 * connection shows Android's "Allow debugging?" prompt on the TV.
 *
 * Protocol: https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/protocol.txt
 */
class LocalAdb(private val keyDir: File, private val host: String = "127.0.0.1", private val port: Int = 5555) {

    private val keys: KeyPair by lazy { loadOrCreateKeys() }

    /** Runs a shell command and returns its output. [authWaitMs] is how long to wait for the user to allow us. */
    fun shell(command: String, authWaitMs: Int = 4000): String = session("shell:$command", authWaitMs, null, 0L)

    /**
     * Runs [command] through adbd's `exec:` (raw, no terminal) with the first [length] bytes of [stdin] as its standard
     * input, and returns its output: a file onto the box where only the shell may read it (the self-update's APK). The
     * command reads exactly [length] bytes (`head -c`): adbd gives no end-of-file while the connection stays open.
     */
    fun exec(command: String, stdin: InputStream, length: Long, authWaitMs: Int = 4000): String =
        session("exec:$command", authWaitMs, stdin, length)

    private fun session(service: String, authWaitMs: Int, stdin: InputStream?, length: Long): String {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(host, port), 2000)
            sock.soTimeout = 10_000
            val input = DataInputStream(sock.getInputStream())
            val out = sock.getOutputStream()
            fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) = out.write(packet(cmd, a0, a1, data))

            send(CNXN, VERSION, MAX_DATA, "host::features=shell_v2\u0000".toByteArray())
            var remoteMax = 0
            var sentSignature = false
            var sentKey = false
            while (true) {
                if (sentKey) sock.soTimeout = authWaitMs
                val m = try { read(input) } catch (e: SocketTimeoutException) {
                    // After our key: the TV's "Allow debugging?" was not confirmed in time.
                    if (sentKey) throw AdbAuthException("adb: not allowed on the TV") else throw e
                }
                when (m.cmd) {
                    CNXN -> { remoteMax = m.a1; break }
                    AUTH -> if (m.a0 == AUTH_TOKEN) {
                        if (!sentSignature) {
                            send(AUTH, AUTH_SIGNATURE, 0, sign(m.data))
                            sentSignature = true
                        } else if (!sentKey) {
                            send(AUTH, AUTH_RSAPUBLICKEY, 0, publicKeyString().toByteArray() + 0.toByte())
                            sentKey = true
                        } else throw AdbAuthException("adb: not authorized")
                    }
                    else -> throw IOException("adb: unexpected ${m.cmd.toString(16)}")
                }
            }
            sock.soTimeout = 10_000
            val localId = 1
            send(OPEN, localId, 0, "$service\u0000".toByteArray())
            val result = ByteArrayOutputStream()
            var remoteId = 0
            // Standard input in packets of at most the box's size, each after the box took the one before (its OKAY).
            var left = if (stdin == null) 0L else length
            val chunk = ByteArray((if (remoteMax > 0) remoteMax else 4096).coerceIn(4096, 64 * 1024))
            while (true) {
                val m = read(input)
                when (m.cmd) {
                    OKAY -> {
                        remoteId = m.a0
                        if (left > 0 && stdin != null) {
                            val n = stdin.read(chunk, 0, minOf(left, chunk.size.toLong()).toInt())
                            if (n < 0) throw IOException("adb: input ended $left bytes early")
                            send(WRTE, localId, remoteId, if (n == chunk.size) chunk else chunk.copyOf(n))
                            left -= n
                        }
                    }
                    WRTE -> { result.write(m.data); send(OKAY, localId, m.a0) }
                    CLSE -> { if (remoteId != 0) send(CLSE, localId, remoteId); break }
                    else -> {}
                }
            }
            return result.toString("UTF-8")
        }
    }

    /** Whether our key is already allowed (no prompt). */
    fun authorized(): Boolean = try { shell("echo ok", 1500).trim() == "ok" } catch (e: Exception) { false }

    // ---- wire format ---------------------------------------------------------------------------------------

    private class Msg(val cmd: Int, val a0: Int, val a1: Int, val data: ByteArray)

    private fun packet(cmd: Int, a0: Int, a1: Int, data: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0
        for (x in data) sum += x.toInt() and 0xFF
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(sum).putInt(cmd.inv()).put(data)
        return b.array()
    }

    private fun read(input: DataInputStream): Msg {
        val h = ByteArray(24)
        input.readFully(h)
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.int
        val a0 = b.int
        val a1 = b.int
        val len = b.int
        if (len < 0 || len > MAX_DATA * 4) throw IOException("adb: bad length")
        val data = ByteArray(len)
        input.readFully(data)
        return Msg(cmd, a0, a1, data)
    }

    // ---- keys ------------------------------------------------------------------------------------------------

    private fun sign(token: ByteArray): ByteArray {
        // adbd verifies RSA_verify(NID_sha1, token): PKCS#1 v1.5 over the SHA-1 DigestInfo with the token as digest.
        val sig = Signature.getInstance("NONEwithRSA")
        sig.initSign(keys.private)
        sig.update(SHA1_DIGEST_INFO)
        sig.update(token)
        return sig.sign()
    }

    /** Android's adb public key format: base64(RSAPublicKey struct) + " user@host". */
    private fun publicKeyString(): String {
        val pub = keys.public as RSAPublicKey
        val n = pub.modulus
        val words = 2048 / 32
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = n.mod(r32).modInverse(r32).negate().mod(r32).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(n)
        val b = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(words).putInt(n0inv)
        putWords(b, n, words)
        putWords(b, rr, words)
        b.putInt(pub.publicExponent.toInt())
        return Base64.encodeToString(b.array(), Base64.NO_WRAP) + " navi@tvbox"
    }

    private fun putWords(b: ByteBuffer, v: BigInteger, words: Int) {
        val mask = BigInteger.valueOf(0xFFFFFFFFL)
        var x = v
        repeat(words) {
            b.putInt(x.and(mask).toLong().toInt())
            x = x.shiftRight(32)
        }
    }

    /**
     * The key pair from `adbkey` (PKCS#8; the public half comes from its CRT fields, so `adbkey.pub` cannot disagree
     * with it). Missing or unreadable (a write cut short): a new pair, written atomically (`adbkey` last, it decides);
     * the TV then asks to allow it once more.
     */
    private fun loadOrCreateKeys(): KeyPair {
        val priv = File(keyDir, "adbkey")
        val pub = File(keyDir, "adbkey.pub")
        val kf = KeyFactory.getInstance("RSA")
        if (priv.isFile) try {
            val key = kf.generatePrivate(PKCS8EncodedKeySpec(priv.readBytes()))
            val public = if (key is RSAPrivateCrtKey) kf.generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
                else kf.generatePublic(X509EncodedKeySpec(pub.readBytes()))
            return KeyPair(public, key)
        } catch (e: Exception) {
            Log.w(TAG, "adb key unreadable (${e.javaClass.simpleName}): a new one, the TV asks to allow it once more")
        }
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        keyDir.mkdirs()
        writeAtomically(pub, kp.public.encoded)
        writeAtomically(priv, kp.private.encoded)
        return kp
    }

    /** Through a synced temporary file and a rename: a power cut leaves the old file or the new one, never half. */
    private fun writeAtomically(file: File, bytes: ByteArray) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        if (!tmp.renameTo(file)) throw IOException("adb: cannot store the key")
    }

    companion object {
        private const val TAG = "NaviAdb"
        private const val CNXN = 0x4e584e43
        private const val AUTH = 0x48545541
        private const val OPEN = 0x4e45504f
        private const val OKAY = 0x59414b4f
        private const val CLSE = 0x45534c43
        private const val WRTE = 0x45545257
        private const val VERSION = 0x01000001
        private const val MAX_DATA = 256 * 1024
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )
    }
}
