package com.example.util

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Compact, self-contained ISO-18004 QR Code Version 2-L (25x25 modules, up to 32 UTF-8 bytes)
 * generator using exact GF(256) Reed-Solomon error correction (10 EC codewords) and Mask 0.
 * Produces genuinely scannable QR codes for `tel:+91...` or `https://wa.me/91...` links.
 */
object SimpleQrGenerator {

    private const val SIZE = 25
    private const val DATA_CODEWORDS = 34
    private const val EC_CODEWORDS = 10

    fun encode(content: String): Array<BooleanArray> {
        val rawBytes = content.toByteArray(Charsets.UTF_8).take(32)
        val bits = ArrayList<Int>(DATA_CODEWORDS * 8)

        // Byte mode indicator (0100) + 8-bit length
        appendBits(bits, 0b0100, 4)
        appendBits(bits, rawBytes.size, 8)
        for (b in rawBytes) {
            appendBits(bits, b.toInt() and 0xFF, 8)
        }
        // Terminator up to 4 zero bits
        val maxBits = DATA_CODEWORDS * 8
        val term = minOf(4, maxBits - bits.size)
        appendBits(bits, 0, term)
        // Byte align
        while (bits.size % 8 != 0) bits.add(0)
        // Pad codewords 0xEC, 0x11
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (bits.size < maxBits) {
            appendBits(bits, padBytes[padIdx % 2], 8)
            padIdx++
        }

        val data = IntArray(DATA_CODEWORDS) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }
        val ec = computeReedSolomon(data, EC_CODEWORDS)
        val allBytes = IntArray(DATA_CODEWORDS + EC_CODEWORDS)
        data.copyInto(allBytes, 0)
        ec.copyInto(allBytes, DATA_CODEWORDS)

        val modules = Array(SIZE) { BooleanArray(SIZE) }
        val isFunction = Array(SIZE) { BooleanArray(SIZE) }

        placeFinder(modules, isFunction, 0, 0)
        placeFinder(modules, isFunction, SIZE - 7, 0)
        placeFinder(modules, isFunction, 0, SIZE - 7)
        placeAlignment(modules, isFunction, 18, 18)

        // Timing patterns
        for (i in 8 until SIZE - 8) {
            val dark = (i % 2 == 0)
            modules[6][i] = dark
            isFunction[6][i] = true
            modules[i][6] = dark
            isFunction[i][6] = true
        }
        // Dark module
        modules[SIZE - 8][8] = true
        isFunction[SIZE - 8][8] = true

        // Reserve format info areas
        reserveFormatArea(isFunction)

        // Place data + EC bits in zigzag upward/downward columns
        val totalBits = allBytes.size * 8
        var bitIdx = 0
        var upward = true
        var col = SIZE - 1
        while (col >= 1) {
            if (col == 6) col--
            for (step in 0 until SIZE) {
                val row = if (upward) SIZE - 1 - step else step
                for (dx in 0..1) {
                    val c = col - dx
                    if (!isFunction[row][c]) {
                        val bit = if (bitIdx < totalBits) {
                            ((allBytes[bitIdx / 8] ushr (7 - (bitIdx % 8))) and 1) == 1
                        } else {
                            false
                        }
                        bitIdx++
                        // Mask 0: (row + col) % 2 == 0
                        val masked = if ((row + c) % 2 == 0) !bit else bit
                        modules[row][c] = masked
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        // Write Format Information for Level L (01) + Mask 0 (000) -> pre-masked 15-bit BCH: 0x77C4
        writeFormatBits(modules, 0x77C4)
        return modules
    }

    fun drawQrCode(
        canvas: Canvas,
        content: String,
        dest: RectF,
        darkColor: Int,
        lightColor: Int,
    ) {
        val matrix = encode(content)
        val quietModules = 2
        val totalModules = SIZE + quietModules * 2
        val cell = minOf(dest.width(), dest.height()) / totalModules.toFloat()
        val startX = dest.left + (dest.width() - cell * totalModules) / 2f
        val startY = dest.top + (dest.height() - cell * totalModules) / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lightColor }
        canvas.drawRoundRect(dest, 16f, 16f, bgPaint)

        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = darkColor }
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                if (matrix[r][c]) {
                    val left = startX + (c + quietModules) * cell
                    val top = startY + (r + quietModules) * cell
                    canvas.drawRect(left, top, left + cell + 0.4f, top + cell + 0.4f, fgPaint)
                }
            }
        }
    }

    private fun appendBits(out: MutableList<Int>, value: Int, count: Int) {
        for (i in count - 1 downTo 0) {
            out.add((value ushr i) and 1)
        }
    }

    private fun placeFinder(m: Array<BooleanArray>, fn: Array<BooleanArray>, top: Int, left: Int) {
        for (r in -1..7) {
            for (c in -1..7) {
                val rr = top + r
                val cc = left + c
                if (rr in 0 until SIZE && cc in 0 until SIZE) {
                    val inOuter = r in 0..6 && c in 0..6
                    val dark = inOuter && (
                        r == 0 || r == 6 || c == 0 || c == 6 || (r in 2..4 && c in 2..4)
                    )
                    m[rr][cc] = dark
                    fn[rr][cc] = true
                }
            }
        }
    }

    private fun placeAlignment(m: Array<BooleanArray>, fn: Array<BooleanArray>, centerR: Int, centerC: Int) {
        for (r in -2..2) {
            for (c in -2..2) {
                val dark = maxOf(kotlin.math.abs(r), kotlin.math.abs(c)) != 1
                m[centerR + r][centerC + c] = dark
                fn[centerR + r][centerC + c] = true
            }
        }
    }

    private fun reserveFormatArea(fn: Array<BooleanArray>) {
        for (i in 0..8) {
            if (i != 6) {
                fn[8][i] = true
                fn[i][8] = true
            }
        }
        for (i in SIZE - 8 until SIZE) {
            fn[8][i] = true
            fn[i][8] = true
        }
    }

    private fun writeFormatBits(m: Array<BooleanArray>, format15: Int) {
        fun bit(idx: Int): Boolean = ((format15 ushr idx) and 1) == 1
        // Primary copy around top-left finder
        for (i in 0..5) m[8][i] = bit(14 - i)
        m[8][7] = bit(8)
        m[8][8] = bit(7)
        m[7][8] = bit(6)
        for (i in 0..5) m[5 - i][8] = bit(5 - i)
        // Secondary copy
        for (i in 0..7) m[8][SIZE - 1 - i] = bit(i)
        for (i in 0..6) m[SIZE - 7 + i][8] = bit(14 - i)
    }

    private fun computeReedSolomon(data: IntArray, ecCount: Int): IntArray {
        val gen = IntArray(ecCount + 1)
        gen[0] = 1
        var root = 1
        for (i in 0 until ecCount) {
            for (j in i + 1 downTo 1) {
                gen[j] = gen[j] xor gfMul(gen[j - 1], root)
            }
            root = gfMul(root, 2)
        }
        val rem = IntArray(ecCount)
        for (b in data) {
            val factor = b xor rem[0]
            for (i in 0 until ecCount - 1) rem[i] = rem[i + 1]
            rem[ecCount - 1] = 0
            for (i in 0 until ecCount) {
                rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
            }
        }
        return rem
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var res = 0
        repeat(8) {
            if ((y and 1) != 0) res = res xor x
            val hi = (x and 0x80) != 0
            x = (x shl 1) and 0xFF
            if (hi) x = x xor 0x1D
            y = y ushr 1
        }
        return res
    }
}
