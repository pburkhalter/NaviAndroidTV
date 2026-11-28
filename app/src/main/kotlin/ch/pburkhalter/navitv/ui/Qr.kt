package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Minimal QR code encoder (ISO/IEC 18004): byte mode, error correction level M, versions 1–6 (up to 106 bytes,
 * plenty for a setup URL), mask chosen by the standard penalty rules. Own code instead of a library (no runtime
 * dependencies); follows the structure of Project Nayuki's reference implementation.
 */
class QrCode private constructor(val size: Int, private val modules: Array<BooleanArray>) {
    fun dark(x: Int, y: Int) = modules[y][x]

    companion object {
        // Level M, index = version (1..6).
        private val ECC_PER_BLOCK = intArrayOf(-1, 10, 16, 26, 18, 24, 16)
        private val BLOCKS = intArrayOf(-1, 1, 1, 1, 2, 2, 4)
        private const val FORMAT_M = 0 // M = 00

        fun encode(text: String): QrCode {
            val data = text.toByteArray(Charsets.UTF_8)
            var ver = 1
            while (ver <= 6 && 4 + 8 + data.size * 8 > dataCodewords(ver) * 8) ver++
            require(ver <= 6) { "text too long for a QR code up to version 6" }
            // Segment: byte mode 0100, 8-bit length (versions 1–9), data.
            val bits = BitBuffer()
            bits.append(0b0100, 4)
            bits.append(data.size, 8)
            for (b in data) bits.append(b.toInt() and 0xFF, 8)
            val capacity = dataCodewords(ver) * 8
            bits.append(0, minOf(4, capacity - bits.size))
            bits.append(0, (8 - bits.size % 8) % 8)
            var pad = 0xEC
            while (bits.size < capacity) { bits.append(pad, 8); pad = pad xor 0xEC xor 0x11 }
            val codewords = ByteArray(bits.size / 8) { i -> bits.byteAt(i) }
            return build(ver, interleave(ver, codewords))
        }

        private fun rawModules(ver: Int): Int {
            var r = (16 * ver + 128) * ver + 64
            if (ver >= 2) {
                val n = ver / 7 + 2
                r -= (25 * n - 10) * n - 55
            }
            return r
        }

        private fun dataCodewords(ver: Int) = rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * BLOCKS[ver]

        private fun interleave(ver: Int, data: ByteArray): ByteArray {
            val numBlocks = BLOCKS[ver]
            val eccLen = ECC_PER_BLOCK[ver]
            val raw = rawModules(ver) / 8
            val numShort = numBlocks - raw % numBlocks
            val shortLen = raw / numBlocks
            val divisor = rsDivisor(eccLen)
            val blocks = ArrayList<ByteArray>()
            var k = 0
            for (i in 0 until numBlocks) {
                val datLen = shortLen - eccLen + if (i < numShort) 0 else 1
                val dat = data.copyOfRange(k, k + datLen)
                k += datLen
                val ecc = rsRemainder(dat, divisor)
                val block = ByteArray(shortLen + 1)
                // Short blocks get a dummy byte at the end of their data part, skipped when interleaving.
                System.arraycopy(dat, 0, block, 0, datLen)
                System.arraycopy(ecc, 0, block, shortLen + 1 - eccLen, eccLen)
                blocks += block
            }
            val out = ByteArray(raw)
            var n = 0
            for (i in 0..shortLen) for (j in 0 until numBlocks) {
                if (i != shortLen - eccLen || j >= numShort) out[n++] = blocks[j][i]
            }
            return out
        }

        private fun rsDivisor(degree: Int): ByteArray {
            val r = ByteArray(degree)
            r[degree - 1] = 1
            var root = 1
            for (i in 0 until degree) {
                for (j in 0 until degree) {
                    r[j] = gfMul(r[j].toInt() and 0xFF, root).toByte()
                    if (j + 1 < degree) r[j] = (r[j].toInt() xor r[j + 1].toInt()).toByte()
                }
                root = gfMul(root, 0x02)
            }
            return r
        }

        private fun rsRemainder(data: ByteArray, divisor: ByteArray): ByteArray {
            val r = ByteArray(divisor.size)
            for (b in data) {
                val factor = (b.toInt() xor r[0].toInt()) and 0xFF
                System.arraycopy(r, 1, r, 0, r.size - 1)
                r[r.size - 1] = 0
                for (i in r.indices) r[i] = (r[i].toInt() xor gfMul(divisor[i].toInt() and 0xFF, factor)).toByte()
            }
            return r
        }

        private fun gfMul(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z and 0xFF
        }

        private fun build(ver: Int, codewords: ByteArray): QrCode {
            val size = ver * 4 + 17
            val m = Array(size) { BooleanArray(size) }
            val fn = Array(size) { BooleanArray(size) }
            fun set(x: Int, y: Int, dark: Boolean) { m[y][x] = dark; fn[y][x] = true }

            // Function patterns: timing, finders (with separators), alignment, format placeholder.
            for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
            for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
                for (dy in -4..4) for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x in 0 until size && y in 0 until size) {
                        val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        set(x, y, d != 2 && d != 4)
                    }
                }
            }
            if (ver >= 2) {
                val pos = intArrayOf(6, size - 7) // versions 2–6 have exactly one alignment pattern besides finders
                for (i in pos.indices) for (j in pos.indices) {
                    if ((i == 0 && j == 0) || (i == 0 && j == pos.size - 1) || (i == pos.size - 1 && j == 0)) continue
                    for (dy in -2..2) for (dx in -2..2) set(pos[i] + dx, pos[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                }
            }
            drawFormat(m, fn, size, 0)

            // Data in the zigzag order, skipping function modules.
            var bit = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) for (j in 0..1) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!fn[y][x] && bit < codewords.size * 8) {
                        m[y][x] = ((codewords[bit ushr 3].toInt() ushr (7 - (bit and 7))) and 1) != 0
                        bit++
                    }
                }
                right -= 2
            }

            // Best mask by penalty.
            var best = 0
            var bestPenalty = Int.MAX_VALUE
            for (mask in 0 until 8) {
                applyMask(m, fn, size, mask)
                drawFormat(m, fn, size, mask)
                val p = penalty(m, size)
                if (p < bestPenalty) { bestPenalty = p; best = mask }
                applyMask(m, fn, size, mask) // undo (XOR)
            }
            applyMask(m, fn, size, best)
            drawFormat(m, fn, size, best)
            return QrCode(size, m)
        }

        private fun drawFormat(m: Array<BooleanArray>, fn: Array<BooleanArray>, size: Int, mask: Int) {
            val data = (FORMAT_M shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            fun b(i: Int) = ((bits ushr i) and 1) != 0
            fun set(x: Int, y: Int, d: Boolean) { m[y][x] = d; fn[y][x] = true }
            for (i in 0..5) set(8, i, b(i))
            set(8, 7, b(6)); set(8, 8, b(7)); set(7, 8, b(8))
            for (i in 9..14) set(14 - i, 8, b(i))
            for (i in 0..7) set(size - 1 - i, 8, b(i))
            for (i in 8..14) set(8, size - 15 + i, b(i))
            set(8, size - 8, true)
        }

        private fun applyMask(m: Array<BooleanArray>, fn: Array<BooleanArray>, size: Int, mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                if (fn[y][x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert) m[y][x] = !m[y][x]
            }
        }

        private fun penalty(m: Array<BooleanArray>, size: Int): Int {
            var p = 0
            fun line(get: (Int) -> Boolean) {
                var run = 1
                for (i in 1 until size) {
                    if (get(i) == get(i - 1)) { run++; if (run == 5) p += 3 else if (run > 5) p++ } else run = 1
                }
                // Finder-like 1:1:3:1:1 with four light modules on one side.
                for (i in 0..size - 11) {
                    val a = BooleanArray(11) { get(i + it) }
                    val f1 = a[0] && !a[1] && a[2] && a[3] && a[4] && !a[5] && a[6] && !a[7] && !a[8] && !a[9] && !a[10]
                    val f2 = !a[0] && !a[1] && !a[2] && !a[3] && a[4] && !a[5] && a[6] && a[7] && a[8] && !a[9] && a[10]
                    if (f1 || f2) p += 40
                }
            }
            for (y in 0 until size) line { m[y][it] }
            for (x in 0 until size) line { m[it][x] }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = m[y][x]
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) p += 3
            }
            var dark = 0
            for (row in m) for (c in row) if (c) dark++
            val total = size * size
            val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            p += maxOf(0, k) * 10
            return p
        }
    }

    private class BitBuffer {
        private val bytes = ArrayList<Int>()
        var size = 0
            private set

        fun append(value: Int, len: Int) {
            for (i in len - 1 downTo 0) {
                if (size % 8 == 0) bytes += 0
                val bit = (value ushr i) and 1
                bytes[size / 8] = bytes[size / 8] or (bit shl (7 - size % 8))
                size++
            }
        }

        fun byteAt(i: Int): Byte = bytes[i].toByte()
    }
}

/** Draws a QR code on a white rounded card with the standard 4-module quiet zone. */
class QrView(ctx: Context) : View(ctx) {
    var code: QrCode? = null
        set(v) { field = v; invalidate() }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val black = Paint().apply { color = 0xFF0B0E1A.toInt() }
    private val card = RectF()

    init { isFocusable = false }

    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        val q = code ?: return
        card.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(card, 10f.dp, 10f.dp, white)
        val n = q.size + 8
        val cell = minOf(width, height) / n.toFloat()
        val ox = (width - cell * q.size) / 2
        val oy = (height - cell * q.size) / 2
        for (y in 0 until q.size) for (x in 0 until q.size) {
            if (q.dark(x, y)) canvas.drawRect(ox + x * cell, oy + y * cell, ox + (x + 1) * cell + 0.5f, oy + (y + 1) * cell + 0.5f, black)
        }
    }
}
