package com.gowthaman.steady.logic

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One fix from whatever the platform calls a location provider. */
data class Fix(
    val latitude: Double,
    val longitude: Double,
    /** Milliseconds, from the same clock throughout a run. */
    val timeMs: Long,
    /** Horizontal accuracy in metres, as the provider reports it. */
    val accuracyM: Float,
)

/**
 * Distance and pace from a stream of fixes.
 *
 * All of the judgement is here rather than in the Android layer, because none of it is
 * Android: which fixes to believe, how far apart two points are, and how to turn a jittery
 * sequence into a number worth showing. The platform's job is to hand over fixes.
 *
 * Three rules, and each exists because of a specific way GPS lies:
 *
 *  - **A fix with poor accuracy is not a fix.** Under trees or between buildings a phone
 *    will happily report a position it is 40 metres unsure of; believing two of those in a
 *    row invents 80 metres of running that did not happen.
 *  - **A fix implying an impossible speed is a jump, not a sprint.** Providers teleport,
 *    especially at the start of a run before the first satellites are locked.
 *  - **Live pace is averaged over the last stretch, never over the last fix.** Instantaneous
 *    pace from two points a second apart swings by a minute per kilometre while you run in a
 *    straight line, which is worse than useless on a screen somebody is pacing off.
 */
class Track(
    /** Fixes worse than this are dropped. 25 m is generous; a clear sky gives 3-8 m. */
    private val worstAccuracyM: Float = 25f,
    /** Metres per second above which a step is a provider jump. 7 m/s is 2:23 per km. */
    private val maxSpeedMps: Double = 7.0,
    /** Live pace is averaged over at least this far, so it stops swinging. */
    private val paceWindowM: Double = 200.0,
) {
    private val kept = ArrayList<Fix>()

    /** Total distance in metres, from the fixes that were believed. */
    var distanceM: Double = 0.0
        private set

    /** Fixes offered and thrown away, so a screen can say "waiting for a better signal". */
    var rejected: Int = 0
        private set

    val fixes: Int get() = kept.size

    /** True once there is enough to show a distance at all. */
    val ready: Boolean get() = kept.size >= 2

    /**
     * Offers a fix. Returns true when it was believed.
     *
     * The first acceptable fix is always kept: there is nothing to compare it against, and a
     * run has to start somewhere.
     */
    fun add(fix: Fix): Boolean {
        if (fix.accuracyM > worstAccuracyM || fix.accuracyM < 0f) {
            rejected++
            return false
        }
        val last = kept.lastOrNull()
        if (last == null) {
            kept.add(fix)
            return true
        }

        val seconds = (fix.timeMs - last.timeMs) / 1000.0
        if (seconds <= 0.0) {
            // Out of order, or the same instant twice. Nothing to learn from it.
            rejected++
            return false
        }

        val metres = distance(last, fix)
        if (metres / seconds > maxSpeedMps) {
            // Faster than anybody reading this is running. The provider jumped.
            rejected++
            return false
        }

        kept.add(fix)
        distanceM += metres
        return true
    }

    /**
     * Pace over the last [paceWindowM] metres, in seconds per kilometre, or null.
     *
     * Null until there is a window's worth to average, because a number that swings by a
     * minute between glances is worse than no number: somebody pacing off it will chase it.
     */
    fun livePaceSecPerKm(): Int? {
        if (kept.size < 3) return null
        var metres = 0.0
        var index = kept.lastIndex
        while (index > 0 && metres < paceWindowM) {
            metres += distance(kept[index - 1], kept[index])
            index--
        }
        if (metres < paceWindowM / 2) return null
        val seconds = (kept.last().timeMs - kept[index].timeMs) / 1000.0
        if (seconds <= 0.0 || metres <= 0.0) return null
        return (seconds / metres * 1000).toInt().takeIf { it in 120..1800 }
    }

    /** Average pace over everything so far, which is what gets logged. */
    fun averagePaceSecPerKm(): Int? {
        if (!ready || distanceM < 50) return null
        val seconds = (kept.last().timeMs - kept.first().timeMs) / 1000.0
        if (seconds <= 0.0) return null
        return (seconds / distanceM * 1000).toInt()
    }

    /** Distance covered since [fromDistanceM], for counting out a measured rep. */
    fun since(fromDistanceM: Double): Double = (distanceM - fromDistanceM).coerceAtLeast(0.0)

    fun reset() {
        kept.clear()
        distanceM = 0.0
        rejected = 0
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_000.0

        /**
         * Metres between two fixes, by the haversine formula.
         *
         * Spherical rather than ellipsoidal: the error against WGS-84 is about 0.3%, which
         * over a 10 km run is thirty metres and far smaller than the noise in the fixes
         * themselves. Anything more precise would be false precision.
         */
        fun distance(a: Fix, b: Fix): Double {
            val dLat = (b.latitude - a.latitude).radians()
            val dLon = (b.longitude - a.longitude).radians()
            val lat1 = a.latitude.radians()
            val lat2 = b.latitude.radians()
            val h = sin(dLat / 2) * sin(dLat / 2) +
                cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
        }

        private fun Double.radians(): Double = this * 0.017453292519943295

        /** How far off a target pace, as something a screen can colour. */
        fun drift(actualSecPerKm: Int, targetSecPerKm: Int): Int = actualSecPerKm - targetSecPerKm

        /** Within this many seconds per km, a pace is on target rather than off it. */
        const val ON_TARGET_SEC = 8

        fun onTarget(actualSecPerKm: Int, targetSecPerKm: Int): Boolean =
            abs(drift(actualSecPerKm, targetSecPerKm)) <= ON_TARGET_SEC
    }
}
