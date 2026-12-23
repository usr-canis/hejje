package com.canis.hejje.ui.live

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The tiger's body (`assets/tiger.bin`, drawn for Hejje): [vertices] of [STRIDE] bytes each, being a place
 * (three shorts, 16,000 to the unit), a direction (three bytes) and up to four bones with their share, then
 * the triangles' [indices].
 */
internal class TigerBody(bytes: ByteArray) {
    val vertices: ByteBuffer
    val indices: ByteBuffer
    val count: Int
    private val points: Int
    /** Every so many points: enough to know how low it reaches. */
    private val x: DoubleArray
    private val y: DoubleArray
    private val z: DoubleArray
    private val bone: IntArray
    private val share: DoubleArray

    init {
        val b = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        val r = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        points = r.getInt(0); count = r.getInt(4)
        fun part(from: Int, size: Int): ByteBuffer { b.position(from); b.limit(from + size); return b.slice().order(ByteOrder.nativeOrder()).also { b.clear() } }
        vertices = part(HEAD, points * STRIDE)
        indices = part(HEAD + points * STRIDE, count * 2)
        val some = 0 until points step 17
        fun at(i: Int, k: Int) = HEAD + i * STRIDE + k
        x = some.map { r.getShort(at(it, 0)) / UNIT }.toDoubleArray()
        y = some.map { r.getShort(at(it, 2)) / UNIT }.toDoubleArray()
        z = some.map { r.getShort(at(it, 4)) / UNIT }.toDoubleArray()
        bone = some.flatMap { i -> (0..3).map { r.get(at(i, BONE + it)).toInt() and 255 } }.toIntArray()
        share = some.flatMap { i -> (0..3).map { (r.get(at(i, SHARE + it)).toInt() and 255) / 255.0 } }.toDoubleArray()
    }

    /** How low the body reaches with these bones. */
    fun lowest(m: Array<DoubleArray>): Double {
        var low = 9.0
        for (i in x.indices) {
            var h = 0.0
            for (k in 0..3) {
                val s = share[i * 4 + k]
                if (s == 0.0) continue
                val b = m[bone[i * 4 + k]]
                h += s * (b[8] * x[i] + b[9] * y[i] + b[10] * z[i] + b[11])
            }
            if (h < low) low = h
        }
        return low
    }

    companion object {
        const val STRIDE = 20
        const val NORMAL = 8
        const val BONE = 12
        const val SHARE = 16
        private const val HEAD = 8
        private const val UNIT = 16_000.0

        fun read(s: InputStream) = s.use { TigerBody(it.readBytes()) }
    }
}
