// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Recibe muestras una a una sin crear objetos (una lambda normal empaquetaría cada Float). */
fun interface FloatSink {
    fun put(x: Float)
}

/** Cambia la frecuencia de muestreo a trozos con un filtro sinc en ventana (razón entera up/down). */
class Resampler(from: Int, to: Int) {
    private val g = gcd(from, to)
    private val up = to / g
    private val down = from / g
    private val half: Int
    private val taps: Int
    private val phases: Array<FloatArray>

    private var buf = FloatArray(1 shl 15)
    private var len: Int
    private var base = 0L // índice de entrada de buf[0], contando el relleno inicial
    private var out = 0L

    init {
        val cutoff = min(1.0, up.toDouble() / down) * 0.94
        half = ceil(12 / cutoff).toInt()
        taps = 2 * half
        phases = Array(up) { p ->
            val frac = p.toDouble() / up
            val h = DoubleArray(taps) { i ->
                val x = (i - half + 1) - frac
                val s = if (x == 0.0) cutoff else sin(PI * cutoff * x) / (PI * x)
                val w = 0.5 + 0.5 * cos(PI * x / (half + 1))
                s * w
            }
            val sum = h.sum()
            FloatArray(taps) { (h[it] / sum).toFloat() }
        }
        len = half - 1 // silencio previo para centrar el filtro
    }

    fun push(x: FloatArray, n: Int, sink: FloatSink) {
        if (up == down) {
            for (i in 0 until n) sink.put(x[i])
            return
        }
        if (len + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + n))
        x.copyInto(buf, len, 0, n)
        len += n
        drain(sink)
    }

    fun finish(sink: FloatSink) {
        if (up != down) push(FloatArray(half), half, sink)
    }

    private fun drain(sink: FloatSink) {
        while (true) {
            val start = (out * down / up - base).toInt()
            if (start + taps > len) {
                // Descarta lo que ya no hace falta.
                val drop = start.coerceIn(0, len)
                buf.copyInto(buf, 0, drop, len)
                len -= drop
                base += drop
                return
            }
            val h = phases[(out * down % up).toInt()]
            var s = 0f
            for (i in 0 until taps) s += buf[start + i] * h[i]
            sink.put(s)
            out++
        }
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
