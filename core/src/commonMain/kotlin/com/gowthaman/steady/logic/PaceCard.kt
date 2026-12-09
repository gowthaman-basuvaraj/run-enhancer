package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Zone
import com.gowthaman.steady.data.formatTime
import kotlinx.datetime.LocalDate

/** A pace, or a band of pace, in seconds per kilometre. */
data class PaceRange(val fastSec: Int, val slowSec: Int) {

    val midSec: Int get() = (fastSec + slowSec) / 2

    val fixed: Boolean get() = fastSec == slowSec

    fun shifted(bySec: Int): PaceRange = PaceRange(fastSec + bySec, slowSec + bySec)

    /** "6:00" when it is a single pace, "9:39-10:24" when it is a band. */
    val text: String
        get() = if (fixed) formatTime(fastSec) else "${formatTime(fastSec)}-${formatTime(slowSec)}"
}

data class ResolvedZone(
    val key: String,
    val label: String,
    val effort: Int?,
    val breathTest: String?,
    /** What the effort is for. One sentence, from the plan file. */
    val purpose: String?,
    val range: PaceRange?,
    /** True for walking and pickups: an effort with no pace target at all. */
    val untimed: Boolean,
    /** True for goal pace: it does not move when the anchor does. */
    val fixedPace: Boolean,
)

/**
 * The four paces, priced from one test result.
 *
 * The whole point of this type is that it is derived and therefore cheap to throw away. Log
 * a check-up and the next card prices every session in the plan differently -- 48 of them,
 * in the sub-6 plan -- without a single session needing to be edited. That is why the plan
 * file stores offsets rather than paces.
 */
data class PaceCard(
    /** The anchoring test's time, in seconds. */
    val anchorSec: Int,
    /** Seconds per kilometre for the anchoring test. */
    val testPaceSec: Int,
    /** When the anchoring test was run, or null when this card is from the fallback. */
    val anchoredOn: LocalDate?,
    val zones: List<ResolvedZone>,
) {
    /** True before the first valid check-up exists, when the numbers are the plan's guess. */
    val fromFallback: Boolean get() = anchoredOn == null

    private val byKey: Map<String, ResolvedZone> = zones.associateBy { it.key }

    fun zone(key: String?): ResolvedZone? = key?.let { byKey[it] }

    /** The band for a zone, shifted by a step's own offset. Null for untimed efforts. */
    fun range(key: String?, offsetSec: Int = 0): PaceRange? =
        zone(key)?.range?.let { if (offsetSec == 0) it else it.shifted(offsetSec) }

    /** What the app prints next to a step: "9:39-10:24 /km", or nothing at all. */
    fun paceText(key: String?, offsetSec: Int = 0): String? = range(key, offsetSec)?.text
}

object PaceCards {

    /**
     * The card as it stands, given everything logged.
     *
     * Only *valid* results of the plan's anchoring test count. A check-up run in the heat,
     * on the wrong route, or with a chest infection is a real thing that happened and a
     * terrible thing to price six weeks of training from, so recording it with valid=false
     * keeps it in the history and out of the card.
     */
    fun of(plan: Plan, tests: List<TestResult>): PaceCard {
        val anchor = latestAnchoring(plan, tests)
        val distanceM = anchor?.distanceM?.takeIf { it > 0 }
            ?: plan.anchorTest?.distanceM
            ?: 5000
        val anchorSec = anchor?.durationSec ?: plan.anchor.fallbackTestSec
        val testPace = anchorSec * 1000 / distanceM
        return PaceCard(
            anchorSec = anchorSec,
            testPaceSec = testPace,
            anchoredOn = anchor?.date,
            zones = plan.anchor.zones.map { resolve(it, testPace) },
        )
    }

    /**
     * The card a given check-up time would produce.
     *
     * For previewing: the plan creator shows the paces a block would be run at before the
     * block exists, and the only thing it has to go on is the time somebody has just typed.
     * Going through [of] would price it from the plan's fallback instead, which for a plan
     * six blocks old is the guess it started life with -- the preview would show paces from
     * a run done half a year ago.
     */
    fun forAnchor(plan: Plan, anchorSec: Int): PaceCard {
        val distanceM = plan.anchorTest?.distanceM ?: 5000
        val testPace = anchorSec * 1000 / distanceM
        return PaceCard(
            anchorSec = anchorSec,
            testPaceSec = testPace,
            anchoredOn = null,
            zones = plan.anchor.zones.map { resolve(it, testPace) },
        )
    }

    /**
     * The card as it stood before the most recent check-up.
     *
     * Exists for one screen: the moment after logging a test, where the only interesting
     * thing is what moved. "Your easy runs just got 24 seconds a kilometre faster" is worth
     * more than the new number on its own.
     */
    fun before(plan: Plan, tests: List<TestResult>): PaceCard? {
        val anchoring = anchoringResults(plan, tests)
        if (anchoring.size < 2) return if (anchoring.size == 1) of(plan, emptyList()) else null
        return of(plan, tests - anchoring.last())
    }

    private fun resolve(zone: Zone, testPaceSec: Int): ResolvedZone {
        val range = when {
            zone.untimed -> null
            zone.absoluteSecPerKm != null ->
                PaceRange(zone.absoluteSecPerKm, zone.absoluteSecPerKm)
            zone.offsetSecPerKm != null && zone.offsetSecPerKm.size == 2 -> {
                val a = testPaceSec + zone.offsetSecPerKm[0]
                val b = testPaceSec + zone.offsetSecPerKm[1]
                PaceRange(minOf(a, b), maxOf(a, b))
            }
            else -> null
        }
        return ResolvedZone(
            key = zone.key,
            label = zone.label,
            effort = zone.effort,
            breathTest = zone.breathTest,
            purpose = zone.purpose,
            range = range,
            untimed = zone.untimed,
            fixedPace = zone.absoluteSecPerKm != null,
        )
    }

    private fun anchoringResults(plan: Plan, tests: List<TestResult>): List<TestResult> =
        tests.filter { it.testId == plan.anchor.testId && it.valid && it.durationSec > 0 }
            .sortedWith(compareBy({ it.date }, { it.loggedAt }))

    private fun latestAnchoring(plan: Plan, tests: List<TestResult>): TestResult? =
        anchoringResults(plan, tests).lastOrNull()
}
