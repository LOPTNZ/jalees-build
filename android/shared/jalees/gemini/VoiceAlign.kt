package jalees.gemini

import kotlin.math.ln
import kotlin.math.sqrt

/** Where each sentence starts inside Gemini's audio (VoiceAlign.swift): the speech comes without word timings, so it is listened to: its quiet gaps are found, and the sentences' ends matched to them in order, with the letters' weights only as a prior. */
object VoiceAlign {
    class Silence(val start: Double, val end: Double) { val length get() = end - start; val center get() = (start + end) / 2 }
    /** 10 ms of audio */
    const val FRAME = 0.01
    /** the loudness of each 10 ms of 16-bit samples */
    fun envelope(pcm: ByteArray, rate: Int): FloatArray { val per = maxOf(1, Math.round(rate * FRAME).toInt()); val n = pcm.size / 2; val out = FloatArray(n / per); for (f in out.indices) { var acc = 0.0; for (i in f * per until (f + 1) * per) { val v = ((pcm[2 * i].toInt() and 255) or (pcm[2 * i + 1].toInt() shl 8)).toShort() / 32768.0; acc += v * v }; out[f] = sqrt(acc / per).toFloat() }; return out }
    /** The quiet stretches of at least [gap] seconds; quiet is relative to how loud the speech is. */
    fun silences(env: FloatArray, gap: Double): List<Silence> { if (env.isEmpty()) return emptyList(); val s = env.sortedArray(); val limit = maxOf(s[minOf(s.size - 1, s.size * 9 / 10)] * 0.06, 0.0008).toFloat(); val out = ArrayList<Silence>(); var from = -1
        for (i in 0..env.size) { if (i < env.size && env[i] < limit) { if (from < 0) from = i } else if (from >= 0) { if ((i - from) * FRAME >= gap) out.add(Silence(from * FRAME, i * FRAME)); from = -1 } }; return out }
    /** The start of each segment in seconds. [weights]: how long each should take beside the others; [strengths]: the pause expected after each but the last. Null when there are too few pauses to tell. */
    fun align(all: List<Silence>, duration: Double, weights: List<Double>, strengths: List<Double>): List<Double>? { val n = weights.size; if (n == 0 || duration <= 0) return null; val q = all.toMutableList(); var onset = 0.0; var offset = duration
        if (q.isNotEmpty() && q.first().start <= 0.02) onset = q.removeAt(0).end; if (q.isNotEmpty() && q.last().end >= duration - 0.02) offset = q.removeAt(q.size - 1).start; if (n == 1) return listOf(onset); val b = n - 1; val m = q.size; if (m < b || offset <= onset) return null
        val k = (offset - onset) / maxOf(1.0, weights.sum()); fun seg(from: Double, to: Double, i: Int): Double { val r = ln(maxOf(0.05, to - from) / maxOf(0.05, weights[i] * k)); return r * r / 0.32 }; fun sil(j: Int, i: Int): Double { val l = q[j].length; val want = maxOf(0.08, strengths.getOrElse(i) { 0.25 }); return 1.5 * maxOf(0.0, 1 - l / want) - 2 * minOf(l, 0.6) }
        val no = Double.MAX_VALUE; val f = Array(b) { DoubleArray(m) { no } }; val back = Array(b) { IntArray(m) { -1 } }; for (j in 0 until m) f[0][j] = seg(onset, q[j].center, 0) + sil(j, 0)
        for (i in 1 until b) for (j in i until m) { var best = no; var arg = -1; for (p in i - 1 until j) if (f[i - 1][p] < no) { val c = f[i - 1][p] + seg(q[p].center, q[j].center, i); if (c < best) { best = c; arg = p } }; if (arg >= 0) { f[i][j] = best + sil(j, i); back[i][j] = arg } }
        var end = no; var last = -1; for (j in b - 1 until m) if (f[b - 1][j] < no) { val c = f[b - 1][j] + seg(q[j].center, offset, b); if (c < end) { end = c; last = j } }; if (last < 0) return null; val picks = IntArray(b); var j = last; for (i in b - 1 downTo 0) { picks[i] = j; j = back[i][j] }
        // the next sentence starts where the quiet ends; a little early, inside the quiet, so the highlight is never late
        return listOf(onset) + picks.map { q[it].let { s -> maxOf(s.start, s.end - minOf(0.12, s.length / 2)) } } }
    fun proportional(duration: Double, weights: List<Double>): List<Double> { val t = maxOf(1.0, weights.sum()); var acc = 0.0; return weights.map { w -> (duration * acc / t).also { acc += w } } }
    /** pauses of 250, 150 and 90 ms in turn: the first that finds enough of them */
    fun times(env: FloatArray, duration: Double, weights: List<Double>, strengths: List<Double>): List<Double> { if (weights.size < 2) return listOf(0.0); for (g in listOf(0.25, 0.15, 0.09)) align(silences(env, g), duration, weights, strengths)?.let { return it }; return proportional(duration, weights) }
    /** how long a stretch should take, by its sounds, and the pause after it */
    fun weight(s: String, endsPara: Boolean): Double { var w = 0.0; for (c in s) if (c.isDigit()) w += 2.5 else if (c.isLetter()) w += if (c.code < 0x250) 0.9 else 1.0; return w + 4 + if (endsPara) 6 else 0 }
}
