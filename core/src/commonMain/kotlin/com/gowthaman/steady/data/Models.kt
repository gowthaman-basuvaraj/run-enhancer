package com.gowthaman.steady.data

import kotlinx.datetime.LocalDate

/**
 * The log side. Four record types, all append-only, all flat.
 *
 * [RunEntry] is Uncomplicated's cardio row, not a type of our own -- same columns, same
 * file. A run is one row in one place, and both apps read it. Everything Steady adds about
 * a run is in [SlotLink], which points at the cardio row by id rather than copying it.
 *
 * None of these carry a plan position. [SlotLink] carries which slot a run was *for*, which
 * is a fact about that run; where you are in the plan is derived from all of them together.
 */

/** A run, in Uncomplicated's `cardio-YYYY-MM.csv` format. Distance is in [distUnit]. */
data class RunEntry(
    val id: String,
    val date: LocalDate,
    val activity: String,
    val durationSec: Int,
    /** 0.0 when distance was not tracked. */
    val distance: Double,
    val distUnit: String,
    val notes: String = "",
    val loggedAt: Long = 0L,
) {
    /** Seconds per kilometre, or null when there is not enough to say. */
    val paceSecPerKm: Int?
        get() {
            val km = distanceKm ?: return null
            if (km <= 0.0 || durationSec <= 0) return null
            return (durationSec / km).toInt()
        }

    val distanceKm: Double?
        get() = when (distUnit.lowercase()) {
            "km" -> distance
            "mi" -> distance * 1.609344
            else -> null
        }
}

/** What a run was for: the slot it satisfied, and how completely. */
data class SlotLink(
    val id: String,
    val date: LocalDate,
    val runId: String,
    val planId: String,
    val phaseId: String,
    val weekId: String,
    val sessionId: String,
    val status: LinkStatus,
    /** 1 to 5, or 0 for not said. */
    val felt: Int = 0,
    val notes: String = "",
    val loggedAt: Long = 0L,
)

enum class LinkStatus {
    /** The session as written. Only this satisfies a session-completed gate criterion. */
    DONE,

    /** Started and cut short. Counts as a run and as week progress; not as a capability. */
    PARTIAL,

    /** Not run at all, and deliberately passed over. Lets a week complete without it. */
    SKIPPED,
    ;

    val label: String get() = name.lowercase()

    companion object {
        fun from(raw: String): LinkStatus =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: DONE
    }
}

/**
 * A measurement.
 *
 * [valid] is the whole reason this is not just a run with a label. A check-up run in 34
 * degrees, or on the wrong route, or with a chest infection, is a real thing that happened
 * and a terrible thing to price six weeks of training from. Recording it as invalid keeps
 * the history honest without letting it re-anchor the card.
 */
data class TestResult(
    val id: String,
    val date: LocalDate,
    val planId: String,
    val testId: String,
    val distanceM: Int,
    val durationSec: Int,
    val valid: Boolean = true,
    val notes: String = "",
    val loggedAt: Long = 0L,
) {
    val paceSecPerKm: Int get() = if (distanceM <= 0) 0 else durationSec * 1000 / distanceM
}

/**
 * A decision, which is the one thing the fold cannot derive.
 *
 * "You missed the gate by 1.8%, so advance anyway" and "you missed it by 6%, so repeat
 * three weeks" are both correct readings of the same log; which one happened is a choice
 * somebody made. Writing it down is what keeps the fold a pure function and keeps the
 * decision visible rather than silent.
 */
data class PlanEvent(
    val id: String,
    val date: LocalDate,
    val planId: String,
    val phaseId: String,
    val kind: EventKind,
    val detail: String = "",
    val loggedAt: Long = 0L,
)

enum class EventKind {
    /** A plan file was added to the folder. */
    INSTALL,

    /** Past this phase's gate, whether it passed or was close enough. */
    ADVANCE,

    /** Repeat the gate's named weeks and test again. */
    EXTEND,

    /** This plan is no longer the one being run. */
    RETIRE,
    ;

    val label: String get() = name.lowercase()

    companion object {
        fun from(raw: String): EventKind? =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
    }
}

object Units {
    const val KM = "km"
    const val MI = "mi"

    /** What Steady writes into the activity column, and what it recognises back. */
    const val RUN = "Run"
}
