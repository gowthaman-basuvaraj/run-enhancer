package com.gowthaman.steady.logic

import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.Step
import com.gowthaman.steady.data.StepKind

/**
 * One thing to do, for as long as it says, at the pace it says.
 *
 * Flat: a repeat has already been expanded, so step 7 of 23 is step 7 of 23 and the screen
 * walking this list needs no stack. [repIndex] survives the flattening because "rep 3 of 8"
 * is the only thing worth knowing while you are in the middle of one.
 */
data class TimelineStep(
    val index: Int,
    val kind: StepKind,
    val label: String,
    /** The zone this step resolved against, for colouring by effort. */
    val zoneKey: String?,
    val zoneLabel: String?,
    val paceText: String?,
    /** The middle of the step's pace band, in seconds per km. Null for an untimed effort. */
    val paceSecPerKm: Int?,
    val cue: String?,
    val durationSec: Int?,
    val distanceM: Int?,
    /** Seconds from the start of the session to the start of this step. */
    val startSec: Int,
    /** How long this step takes: exact when timed, estimated from pace when measured out. */
    val estimatedSec: Int,
    val repIndex: Int? = null,
    val repCount: Int? = null,
    /** How many pickups, for the one step kind that is counted rather than measured. */
    val count: Int? = null,
) {
    /** "rep 3 of 8", or null when the step is not inside a repeat. */
    val repLabel: String? get() = if (repIndex != null && repCount != null) "rep $repIndex of $repCount" else null

    val timed: Boolean get() = durationSec != null
}

data class Timeline(
    val session: SessionDef,
    val steps: List<TimelineStep>,
    val totalSec: Int,
) {
    val totalMin: Int get() = (totalSec + 30) / 60

    /**
     * Roughly how far the session covers, walking included.
     *
     * Walking counts because a watch counts it: the number this produces is meant to be
     * comparable with what gets logged afterwards, not with the running part alone.
     */
    fun distanceM(card: PaceCard): Int = steps.sumOf { step ->
        step.distanceM ?: run {
            val seconds = step.durationSec ?: return@run 0
            val pace = step.paceSecPerKm ?: when (step.kind) {
                StepKind.WALK, StepKind.RECOVER -> WALK_SEC_PER_KM
                else -> card.testPaceSec
            }
            seconds * 1000 / pace
        }
    }

    companion object {
        /** A brisk walk, for turning a walking step into the ground it covers. */
        const val WALK_SEC_PER_KM = 720
    }
}

object SessionTimelines {

    /**
     * How long one pickup costs, door to door.
     *
     * Twenty seconds quick plus walking until the breath is fully back, which is about a
     * minute. Pickups are deliberately untimed in the plan -- nothing about them should be
     * run against a clock -- so this number exists only to stop a session's estimate being
     * wrong by five minutes.
     */
    const val PICKUP_SEC = 80

    fun of(session: SessionDef, card: PaceCard): Timeline {
        val out = ArrayList<TimelineStep>()
        var clock = 0

        fun emit(step: Step, repIndex: Int?, repCount: Int?) {
            val pace = card.range(step.zone, step.paceOffsetSec)
            val seconds = when {
                step.durationSec != null -> step.durationSec
                step.distanceM != null -> {
                    // No zone means the step is run on feel or all out -- a time trial. The
                    // anchor pace is the only honest estimate available for it.
                    val secPerKm = pace?.midSec ?: card.testPaceSec
                    step.distanceM * secPerKm / 1000
                }
                step.kind == StepKind.PICKUPS -> (step.count ?: 1) * PICKUP_SEC
                else -> 0
            }
            out.add(
                TimelineStep(
                    index = out.size,
                    kind = step.kind,
                    label = step.label ?: defaultLabel(step),
                    zoneKey = step.zone,
                    zoneLabel = card.zone(step.zone)?.label,
                    paceText = pace?.text,
                    paceSecPerKm = pace?.midSec,
                    cue = step.cue,
                    durationSec = step.durationSec,
                    distanceM = step.distanceM,
                    startSec = clock,
                    estimatedSec = seconds,
                    repIndex = repIndex,
                    repCount = repCount,
                    count = step.count,
                )
            )
            clock += seconds
        }

        session.steps.forEach { step ->
            if (step.kind == StepKind.REPEAT) {
                val times = step.times ?: 1
                repeat(times) { rep ->
                    step.steps.forEach { child -> emit(child, rep + 1, times) }
                }
            } else {
                emit(step, null, null)
            }
        }

        return Timeline(session, out, clock)
    }

    private fun defaultLabel(step: Step): String = when (step.kind) {
        StepKind.WALK -> "Walk"
        StepKind.RUN -> "Run"
        StepKind.RECOVER -> "Walk"
        StepKind.PICKUPS -> "Pickups"
        StepKind.FREE -> "Keep moving"
        StepKind.REPEAT -> "Repeat"
    }
}
