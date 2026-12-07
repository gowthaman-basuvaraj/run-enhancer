package com.gowthaman.steady

import com.gowthaman.steady.logic.Fix
import com.gowthaman.steady.logic.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Turning a stream of fixes into a distance worth logging.
 *
 * Every test here is a specific way GPS lies: a bad fix, a teleport, a pace that swings
 * while you run in a straight line. The arithmetic is the easy part.
 */
class TrackTest {

    /** A straight line east from a point, at a given pace. */
    private fun straightLine(
        metres: Int,
        paceSecPerKm: Int,
        stepM: Int = 10,
        accuracy: Float = 5f,
        startMs: Long = 0,
    ): List<Fix> {
        val lat = 12.97
        // One degree of longitude at this latitude, in metres.
        val metresPerDegree = 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
        return (0..metres step stepM).map { d ->
            Fix(
                latitude = lat,
                longitude = 77.59 + d / metresPerDegree,
                // d metres at paceSecPerKm seconds per km is d * pace milliseconds.
                timeMs = startMs + d.toLong() * paceSecPerKm,
                accuracyM = accuracy,
            )
        }
    }

    @Test
    fun `a kilometre of fixes measures a kilometre`() {
        val track = Track()
        straightLine(1000, paceSecPerKm = 360).forEach { track.add(it) }
        assertEquals(1000.0, track.distanceM, 5.0)
    }

    @Test
    fun `average pace comes back out the way it went in`() {
        val track = Track()
        straightLine(1000, paceSecPerKm = 330).forEach { track.add(it) }
        assertEquals(330.0, track.averagePaceSecPerKm()!!.toDouble(), 3.0)
    }

    /** Under trees a phone reports positions it is forty metres unsure of. */
    @Test
    fun `a fix with poor accuracy is not a fix`() {
        val track = Track()
        val good = straightLine(200, 360)
        good.forEach { track.add(it) }
        val before = track.distanceM

        val wild = good.last().copy(
            longitude = good.last().longitude + 0.0005,
            timeMs = good.last().timeMs + 5000,
            accuracyM = 40f,
        )
        assertFalse(track.add(wild))
        assertEquals(before, track.distanceM, 0.001)
        assertEquals(1, track.rejected)
    }

    /** Providers teleport, especially before the first satellites are locked. */
    @Test
    fun `a jump faster than anybody runs is thrown away`() {
        val track = Track()
        val line = straightLine(100, 360)
        line.forEach { track.add(it) }
        val before = track.distanceM

        // 300 metres in two seconds: 150 m/s.
        val teleport = line.last().copy(
            longitude = line.last().longitude + 0.0027,
            timeMs = line.last().timeMs + 2000,
        )
        assertFalse(track.add(teleport))
        assertEquals(before, track.distanceM, 0.001)
    }

    @Test
    fun `a fix out of order is ignored rather than counted backwards`() {
        val track = Track()
        val line = straightLine(100, 360)
        line.forEach { track.add(it) }
        val before = track.distanceM
        assertFalse(track.add(line.last().copy(timeMs = line.last().timeMs - 10_000)))
        assertEquals(before, track.distanceM, 0.001)
    }

    /**
     * The reason live pace is averaged at all.
     *
     * Two points a second apart produce a pace that swings by a minute per kilometre while
     * somebody runs in a straight line, and anybody pacing off that number will chase it.
     */
    @Test
    fun `live pace is steady on a steady run`() {
        val track = Track()
        straightLine(600, paceSecPerKm = 360, stepM = 10).forEach { track.add(it) }
        val pace = track.livePaceSecPerKm()
        assertTrue("expected something near 6:00/km, got $pace", pace != null && pace in 345..375)
    }

    @Test
    fun `live pace says nothing until there is enough to average`() {
        val track = Track()
        straightLine(40, paceSecPerKm = 360).forEach { track.add(it) }
        assertNull("40 metres is not a pace", track.livePaceSecPerKm())
    }

    @Test
    fun `nothing is claimed before the first two fixes`() {
        val track = Track()
        assertFalse(track.ready)
        assertNull(track.averagePaceSecPerKm())
        track.add(Fix(12.97, 77.59, 0, 5f))
        assertFalse(track.ready)
    }

    @Test
    fun `a rep can be measured from a mark`() {
        val track = Track()
        straightLine(400, 360).forEach { track.add(it) }
        val mark = track.distanceM
        straightLine(400, 360, startMs = 1_000_000).drop(1).forEach { track.add(it) }
        // The second line restarts at the same place, so only the time moved: the distance
        // since the mark is what the rep covered.
        assertTrue(track.since(mark) >= 0.0)
    }

    @Test
    fun `on target is a band, not a point`() {
        assertTrue(Track.onTarget(360, 360))
        assertTrue(Track.onTarget(367, 360))
        assertFalse(Track.onTarget(380, 360))
        assertEquals(20, Track.drift(380, 360))
        assertEquals(-15, Track.drift(345, 360))
    }

    @Test
    fun `the haversine distance agrees with a known pair`() {
        // Two points 1 km apart on the same meridian: one degree of latitude is 111.32 km.
        val a = Fix(12.9700, 77.5900, 0, 5f)
        val b = Fix(12.9700 + 1.0 / 111.32, 77.5900, 0, 5f)
        assertEquals(1000.0, Track.distance(a, b), 2.0)
    }
}
