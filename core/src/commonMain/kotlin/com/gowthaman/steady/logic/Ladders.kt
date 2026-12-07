package com.gowthaman.steady.logic

import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.Step
import com.gowthaman.steady.data.StepKind
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.formatTime

/**
 * The session ladders from `docs/plan-method.md`, as data.
 *
 * Five rungs per theme, which is exactly what a six-week block needs: weeks one to three
 * build, week four is the reset, week five is the peak, and week six is the check-up. The
 * document and this file have to agree -- the method is the specification and this is the
 * transcription of it, which is the whole reason the plan creator is allowed to exist.
 *
 * Session ids are deterministic and descriptive (`l70`, `s2x8`, `g3x1k`), so a second block
 * that wants the same session finds the one already in the library rather than adding a
 * near-duplicate beside it.
 */
object Ladders {

    /** Warm-up and cool-down, which are not optional and are the same everywhere. */
    private fun warmUp(pickups: Int, easySec: Int = 600) = listOf(
        Step(kind = StepKind.WALK, label = "Walk to start", durationSec = 180, zone = "walk"),
        Step(kind = StepKind.RUN, label = "Easy warm-up", durationSec = easySec, zone = "easy"),
        Step(kind = StepKind.PICKUPS, label = "Pickups", count = pickups, zone = "pickup"),
        Step(kind = StepKind.WALK, label = "Walk", durationSec = 60, zone = "walk"),
    )

    private val coolDown = Step(
        kind = StepKind.WALK,
        label = "Walk or very easy jog",
        durationSec = 600,
        zone = "walk",
    )

    private fun repeat(times: Int, work: Step, recoverSec: Int) = Step(
        kind = StepKind.REPEAT,
        label = "The work",
        times = times,
        steps = listOf(
            work,
            Step(kind = StepKind.RECOVER, label = "Walk", durationSec = recoverSec, zone = "walk"),
        ),
    )

    // ------------------------------------------------------------------- easy

    /** An easy run of [minutes], with [pickups] at the end of it. */
    fun easy(minutes: Int, pickups: Int = 0): SessionDef = SessionDef(
        id = if (pickups == 0) "e$minutes" else "e${minutes}p$pickups",
        title = if (pickups == 0) {
            "Easy $minutes minutes"
        } else {
            "Easy $minutes minutes, then $pickups pickups"
        },
        kind = SessionKind.EASY,
        intent = if (pickups == 0) {
            "Easy minutes. The cheapest fitness in the plan, and the part people skip."
        } else {
            "Easy minutes, plus a reminder of what quick feels like. Pickups are not a workout."
        },
        steps = buildList {
            add(Step(kind = StepKind.WALK, label = "Walk to start", durationSec = 180, zone = "walk"))
            add(
                Step(
                    kind = StepKind.RUN,
                    label = "Easy running",
                    durationSec = minutes * 60,
                    zone = "easy",
                    cue = if (pickups == 0) "Full sentences, comfortably. If you cannot talk, slow down." else null,
                )
            )
            if (pickups > 0) {
                add(Step(kind = StepKind.PICKUPS, label = "Pickups", count = pickups, zone = "pickup"))
            }
            add(Step(kind = StepKind.WALK, label = "Walk it off", durationSec = 180, zone = "walk"))
        },
    )

    /** The long easy run, which is the session the whole week is built around. */
    fun longRun(minutes: Int): SessionDef = SessionDef(
        id = "l$minutes",
        title = "Long easy run, $minutes minutes",
        kind = SessionKind.LONG,
        intent = "The most important session of the week. Slow enough to talk, the whole way.",
        steps = listOf(
            Step(kind = StepKind.WALK, label = "Walk to start", durationSec = 180, zone = "walk"),
            Step(
                kind = StepKind.RUN,
                label = "Easy running",
                durationSec = minutes * 60,
                zone = "easy",
                cue = if (minutes >= 80) "Take water, and eat something within the hour afterwards." else null,
            ),
            Step(kind = StepKind.WALK, label = "Walk it off", durationSec = 300, zone = "walk"),
        ),
    )

    /** The check-up, which is the one session a plan is priced from. */
    fun timeTrial(distanceM: Int): SessionDef = SessionDef(
        id = "t${slug(distanceM)}",
        title = "Check-up: ${label(distanceM)} time trial",
        kind = SessionKind.TEST,
        intent = "The one number the whole plan is priced from. Same route, same rules, every time.",
        steps = listOf(
            Step(kind = StepKind.WALK, label = "Walk to start", durationSec = 180, zone = "walk"),
            Step(kind = StepKind.RUN, label = "Easy warm-up", durationSec = 600, zone = "easy"),
            Step(kind = StepKind.PICKUPS, label = "Pickups", count = 4, zone = "pickup"),
            Step(kind = StepKind.WALK, label = "Walk", durationSec = 120, zone = "walk"),
            Step(
                kind = StepKind.RUN,
                label = "${label(distanceM)} as fast as you can hold evenly",
                distanceM = distanceM,
                cue = "Second half no slower than the first. Only the last 200 m is all out.",
            ),
            coolDown,
        ),
    )

    /** The target run: the thing the plan is for. */
    fun targetRun(distanceM: Int, goalPaceSecPerKm: Int): SessionDef = SessionDef(
        id = "target",
        title = "Target run: ${label(distanceM)}",
        kind = SessionKind.TEST,
        intent = "The point of the plan.",
        steps = listOf(
            Step(kind = StepKind.WALK, label = "Walk to start", durationSec = 180, zone = "walk"),
            Step(kind = StepKind.RUN, label = "Easy warm-up", durationSec = 600, zone = "easy"),
            Step(kind = StepKind.PICKUPS, label = "Pickups", count = 4, zone = "pickup"),
            Step(kind = StepKind.WALK, label = "Walk", durationSec = 120, zone = "walk"),
            Step(
                kind = StepKind.RUN,
                label = label(distanceM),
                distanceM = distanceM,
                zone = "goal",
                cue = "First kilometre at ${formatTime(goalPaceSecPerKm + 5)}, not " +
                    "${formatTime(goalPaceSecPerKm - 15)}. Going out fast is the only reason a " +
                    "prepared runner misses this.",
            ),
            Step(kind = StepKind.WALK, label = "Walk", durationSec = 600, zone = "walk"),
        ),
    )

    // ---------------------------------------------------------------- the five

    /**
     * The five rungs of a theme, in week order: build, build, build, reset, peak.
     *
     * The fourth is deliberately easier than the first -- that is what a reset week is, and
     * it is when the adaptation lands. The fifth is the one a gate asks you to have
     * completed, which is why it is always the longest continuous effort of the block.
     */
    fun rungs(theme: Theme): List<SessionDef> = when (theme) {
        Theme.MEASURE, Theme.EASY_BASE -> listOf(
            easy(30, 6), easy(30, 6), easy(35, 6), easy(30, 4), easy(35, 8),
        )

        Theme.STEADY -> listOf(
            steady(2, 8, 180), steady(3, 8, 180), steady(2, 12, 240),
            steady(2, 6, 180), steadyContinuous(20),
        )

        Theme.SHORT_FAST -> listOf(
            fastReps(8, 400, 90), hillPushes(10), fastReps(6, 600, 120),
            fastReps(6, 400, 90), hardKilometre(),
        )

        Theme.GOAL_PACE -> listOf(
            goalReps(3, 1000, 180), goalReps(4, 1000, 180), goalReps(2, 2000, 240),
            goalResetWeek(), goalContinuous(3000),
        )

        Theme.LONG_GOAL_PACE -> listOf(
            goalReps(4, 1000, 120), goalReps(3, 2000, 180), goalReps(2, 3000, 240),
            goalReps(3, 1000, 180), goalContinuous(5000),
        )

        Theme.SPECIFIC -> listOf(
            goalReps(6, 1000, 120, offset = -5), goalReps(2, 4000, 240, offset = 5),
            progression(), goalReps(4, 1000, 180, offset = -5), goalReps(3, 2000, 180, offset = -5),
        )
    }

    // ------------------------------------------------------------------ steady

    fun steady(times: Int, minutes: Int, recoverSec: Int): SessionDef = SessionDef(
        id = "s${times}x$minutes",
        title = "$times $minutes-minute steady blocks",
        kind = SessionKind.STEADY,
        intent = "Comfortably hard: three or four words at a time. It should end with you " +
            "thinking you could have done one more.",
        steps = warmUp(2) + listOf(
            repeat(
                times,
                Step(kind = StepKind.RUN, label = "Steady", durationSec = minutes * 60, zone = "steady"),
                recoverSec,
            ),
            coolDown,
        ),
    )

    fun steadyContinuous(minutes: Int): SessionDef = SessionDef(
        id = "s$minutes",
        title = "$minutes minutes steady, unbroken",
        kind = SessionKind.STEADY,
        intent = "The gate session. No walking in the middle -- that is the whole test.",
        steps = warmUp(2) + listOf(
            Step(
                kind = StepKind.RUN,
                label = "Steady, continuous",
                durationSec = minutes * 60,
                zone = "steady",
                cue = "Start at the slow end of the band. You can press in the last third.",
            ),
            coolDown,
        ),
    )

    // -------------------------------------------------------------------- fast

    fun fastReps(times: Int, metres: Int, recoverSec: Int): SessionDef = SessionDef(
        id = "f${times}x$metres",
        title = "$times ${metres} metre reps, fast",
        kind = SessionKind.FAST,
        intent = "Short, fast and fully recovered. Raising the ceiling so Steady sits lower " +
            "under it. Cutting the recovery short makes this worse, not harder.",
        steps = warmUp(4) + listOf(
            repeat(
                times,
                Step(
                    kind = StepKind.RUN,
                    label = "Fast",
                    distanceM = metres,
                    zone = "fast",
                    cue = "The last rep should feel like the first one did.",
                ),
                recoverSec,
            ),
            coolDown,
        ),
    )

    fun hillPushes(times: Int): SessionDef = SessionDef(
        id = "f${times}x1-hill",
        title = "$times one-minute hill pushes",
        kind = SessionKind.FAST,
        intent = "The same stimulus as fast reps with less impact, and it fixes your form " +
            "for free: nobody over-strides uphill.",
        steps = warmUp(4) + listOf(
            Step(
                kind = StepKind.REPEAT,
                label = "The work",
                times = times,
                steps = listOf(
                    Step(
                        kind = StepKind.RUN,
                        label = "Hard, uphill",
                        durationSec = 60,
                        zone = "fast",
                        cue = "Short steps, quick feet, eyes up the hill.",
                    ),
                    Step(kind = StepKind.RECOVER, label = "Walk back down", durationSec = 90, zone = "walk"),
                ),
            ),
            coolDown,
        ),
    )

    fun hardKilometre(): SessionDef = SessionDef(
        id = "f1k-2x600",
        title = "One kilometre hard, then two 600s",
        kind = SessionKind.FAST,
        intent = "The peak of this block: one kilometre as fast as you can hold evenly, which " +
            "is the first honest look at what the next phase will ask for.",
        steps = warmUp(4) + listOf(
            Step(
                kind = StepKind.RUN,
                label = "One kilometre, as fast as you can hold evenly",
                distanceM = 1000,
                cue = "Even. Not a sprint off the line.",
            ),
            Step(kind = StepKind.RECOVER, label = "Walk", durationSec = 180, zone = "walk"),
            repeat(
                2,
                Step(kind = StepKind.RUN, label = "Fast", distanceM = 600, zone = "fast"),
                120,
            ),
            coolDown,
        ),
    )

    // -------------------------------------------------------------------- goal

    fun goalReps(times: Int, metres: Int, recoverSec: Int, offset: Int = 0): SessionDef {
        val suffix = when {
            offset < 0 -> "-fast"
            offset > 0 -> "-easy"
            else -> ""
        }
        val pace = when {
            offset == 0 -> "goal pace"
            else -> "goal pace ${if (offset < 0) "minus" else "plus"} ${kotlin.math.abs(offset)}"
        }
        return SessionDef(
            id = "g${times}x${slug(metres)}$suffix",
            title = "$times ${label(metres)} reps at $pace",
            kind = SessionKind.GOAL,
            intent = "Goal pace, in pieces. Running these slower wastes the session, and so " +
                "does running them faster.",
            steps = warmUp(2) + listOf(
                repeat(
                    times,
                    Step(
                        kind = StepKind.RUN,
                        label = "${label(metres)} at $pace",
                        distanceM = metres,
                        zone = "goal",
                        paceOffsetSec = offset,
                    ),
                    recoverSec,
                ),
                coolDown,
            ),
        )
    }

    fun goalContinuous(metres: Int): SessionDef = SessionDef(
        id = "g${slug(metres)}-cont",
        title = "${label(metres)} at goal pace, unbroken",
        kind = SessionKind.GOAL,
        intent = "The gate session. Controlled, not a time trial: if you finish wanting to " +
            "lie down, you ran it too fast.",
        steps = warmUp(2) + listOf(
            Step(
                kind = StepKind.RUN,
                label = "${label(metres)} at goal pace",
                distanceM = metres,
                zone = "goal",
                cue = "Even kilometres. Boring is correct.",
            ),
            coolDown,
        ),
    )

    /** The reset week of a goal-pace block: less of it, plus a few short fast reps. */
    fun goalResetWeek(): SessionDef = SessionDef(
        id = "g2x1k-4x400",
        title = "Two 1 km at goal pace, then four 400s",
        kind = SessionKind.GOAL,
        intent = "Reset week. Less goal pace than week one, with a few short fast reps to " +
            "keep the legs sharp.",
        steps = warmUp(2) + listOf(
            repeat(
                2,
                Step(kind = StepKind.RUN, label = "1 km at goal pace", distanceM = 1000, zone = "goal"),
                180,
            ),
            Step(
                kind = StepKind.REPEAT,
                label = "Short and fast",
                times = 4,
                steps = listOf(
                    Step(kind = StepKind.RUN, label = "Fast", distanceM = 400, zone = "fast"),
                    Step(kind = StepKind.RECOVER, label = "Walk", durationSec = 90, zone = "walk"),
                ),
            ),
            coolDown,
        ),
    )

    /** A rehearsal the right way round: controlled first, quicker second. */
    fun progression(): SessionDef = SessionDef(
        id = "x8k-prog",
        title = "Eight kilometres, second half at goal pace",
        kind = SessionKind.GOAL,
        intent = "A dress rehearsal run the way the day should go: controlled first, quicker " +
            "second.",
        steps = warmUp(2) + listOf(
            Step(
                kind = StepKind.RUN,
                label = "4 km, fifteen seconds over goal pace",
                distanceM = 4000,
                zone = "goal",
                paceOffsetSec = 15,
            ),
            Step(
                kind = StepKind.RUN,
                label = "4 km at goal pace",
                distanceM = 4000,
                zone = "goal",
                cue = "No break between the halves. This is one run, not two.",
            ),
            coolDown,
        ),
    )

    /**
     * A distance as something an id can be built from: 5k, 800m, 21k.
     *
     * Separate from [label] because ids have to match the schema's slug pattern -- lower
     * case, digits and dashes -- and "5 km" has a space in it. The generated plans validated
     * against the referential checks and would have been rejected by the schema, which is
     * exactly the kind of disagreement the two are supposed to prevent.
     */
    fun slug(metres: Int): String = when {
        metres % 1000 == 0 -> "${metres / 1000}k"
        metres > 1000 -> "${metres / 1000}k${(metres % 1000) / 100}"
        else -> "${metres}m"
    }

    /** "5 km", "800 metre", "21.1 km" -- how a person writes a distance. */
    fun label(metres: Int): String = when {
        metres % 1000 == 0 -> "${metres / 1000} km"
        metres > 1000 -> "${metres / 1000}.${(metres % 1000) / 100} km"
        else -> "$metres metre"
    }
}
