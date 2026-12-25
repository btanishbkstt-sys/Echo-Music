/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 *
 * Ported to Echo Music (echo.music.dsp.audio).
 */

package echo.music.dsp.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log2
import kotlin.math.max

/**
 * Pass-through delay replacement for PeakLimiter (limiter gain reduction removed).
 * Preserves look-ahead buffer sizing and API compatibility without ducking or pumping.
 */
class PeakLimiter {

    var latencyFrames = 0
        private set

    private var channels = 0
    private var delay = DoubleArray(0)
    private var delayPos = 0

    private var pcmDelay = ByteArray(0)
    private var inPcm = false

    private var frame = 0L

    val isResting: Boolean
        get() = true

    fun configure(sampleRate: Int, channels: Int) {
        this.channels = channels
        latencyFrames = (sampleRate * LookaheadSeconds).toInt().coerceAtLeast(1)
        delay = DoubleArray(latencyFrames * channels)
        pcmDelay = ByteArray(latencyFrames * channels * 2)
        reset()
    }

    fun reset() {
        delay.fill(0.0)
        delayPos = 0
        inPcm = false
        frame = 0L
    }

    fun process(buffer: DoubleArray, frames: Int) {
        if (channels == 0 || frames <= 0) return
        if (inPcm) pcmToDoubles()
        delayOnly(buffer, frames)
    }

    private fun delayOnly(buffer: DoubleArray, frames: Int) {
        var i = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val d = delayPos + c
                val late = delay[d]
                delay[d] = buffer[i]
                buffer[i] = late
                i++
            }
            delayPos += channels
            if (delayPos == delay.size) delayPos = 0
        }
        frame += frames
    }

    fun delayPcm(input: ByteBuffer, out: ByteBuffer) {
        if (channels == 0) return
        if (!inPcm) doublesToPcm()
        val bytes = input.remaining()
        val held = pcmDelay.size
        if (held == 0) {
            out.put(input)
            return
        }
        if (bytes >= held) {
            out.put(pcmDelay)
            val end = input.limit()
            input.limit(input.position() + bytes - held)
            out.put(input)
            input.limit(end)
            input.get(pcmDelay)
        } else {
            out.put(pcmDelay, 0, bytes)
            System.arraycopy(pcmDelay, bytes, pcmDelay, 0, held - bytes)
            input.get(pcmDelay, held - bytes, bytes)
        }
        frame += bytes / (2 * channels)
    }

    private fun doublesToPcm() {
        val pcm = ByteBuffer.wrap(pcmDelay).order(ByteOrder.nativeOrder())
        for (k in delay.indices) {
            var d = delayPos + k
            if (d >= delay.size) d -= delay.size
            pcm.putShort(floatToPcm16(delay[d]))
        }
        inPcm = true
    }

    private fun pcmToDoubles() {
        val pcm = ByteBuffer.wrap(pcmDelay).order(ByteOrder.nativeOrder())
        for (k in delay.indices) delay[k] = pcm.getShort() / 32768.0
        delayPos = 0
        inPcm = false
    }

    private fun floatToPcm16(sample: Double): Short {
        val scaled = (sample * 32767.0).toInt()
        return scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    companion object {
        private const val LookaheadSeconds = 0.005
        private const val BoostRoomDb = 4.0

        fun boostRoomDb(frequency: Double): Double =
            BoostRoomDb + 3.0 * max(0.0, log2(frequency / 1000.0))
    }
}
