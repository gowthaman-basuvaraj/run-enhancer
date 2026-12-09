package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Anchor
import com.gowthaman.steady.data.Gate
import com.gowthaman.steady.data.Goal
import com.gowthaman.steady.data.Marker
import com.gowthaman.steady.data.MinSessionsCriterion
import com.gowthaman.steady.data.OnExhausted
import com.gowthaman.steady.data.OnMiss
import com.gowthaman.steady.data.Outcome
import com.gowthaman.steady.data.Phase
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.RunsPerWeek
import com.gowthaman.steady.data.SessionCriterion
import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.Slot
import com.gowthaman.steady.data.TestCriterion
import com.gowthaman.steady.data.TestDef
import com.gowthaman.steady.data.TestKind
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.Week
import com.gowthaman.steady.data.WeekKind
import com.gowthaman.steady.data.Zone
import com.gowthaman.steady.data.formatTime
import kotlin.math.roundToInt

/**
 * The paper method, executable.
 *
 * `docs/plan-method.md` is the specification: a target you can test, a check-up to anchor
 * the paces, four offsets, one theme per block, a six-by-three grid filled in three passes,
 * and a gate written down before the block starts. This builds exactly that and nothing
 * more -- it is a transcription tool, not a coach.
 *
 * The constraint that keeps it honest is that it may only produce plans a person could have
 * written by hand. The moment it can emit something the schema cannot express plainly, or
 * something the method does not describe, the JSON has stopped being the contract.
 *
 * One block at a time, deliberately. A plan written in January for May is fiction: it
 * assumes a fitness level you have not reached. [addBlock] is the operation you run at a
 * gate, with the check-up you just took.
 */
object PlanBuilder {

    /** The ladder, in order. Each rung needs the one below it. */
    val THEME_ORDER = listOf(
        Theme.EASY_BASE,
        Theme.STEADY,
        Theme.SHORT_FAST,
        Theme.GOAL_PACE,
        Theme.LONG_GOAL_PACE,
        Theme.SPECIFIC,
    )

    /**
     * How much to take off the check-up time, by block.
     *
     * The table from the method, as midpoints: 5-7% for the first block, 6-8% for the second
     * and so on down to 2-4%. A block that promises more than this is lying, and the runner
     * trains to the lie.
     */
    private val EXPECTED_GAIN_PCT = listOf(6.0, 7.0, 6.0, 6.0, 5.0, 3.0)

    /** Past this, a plan is paying for endurance its goal will not use. */
    private fun longRunCeiling(goalDistanceM: Int): Int = when {
        goalDistanceM <= 5_000 -> 70
        goalDistanceM <= 10_000 -> 100
        goalDistanceM <= 21_100 -> 135
        else -> 150
    }

    /** The anchoring check-up for a goal: short enough to cost nothing, long enough to mean something. */
    private fun anchorDistance(goalDistanceM: Int): Int = if (goalDistanceM <= 5_000) goalDistanceM else 5_000

    /**
     * A plan with nothing in it but the measuring phase.
     *
     * Phase 0 has no gate: you cannot anchor paces to a guess, so the first two weeks exist
     * to replace one with a number. Blocks are added to it, one at a time, with [addBlock].
     */
    fun newPlan(
        id: String,
        name: String,
        goalDistanceM: Int,
        goalPaceSecPerKm: Int,
        anchorTestSec: Int,
        runsPerWeek: Int,
        author: String? = null,
        createdOn: String? = null,
        subtitle: String? = null,
    ): Plan {
        require(runsPerWeek in 2..5) { "A week of $runsPerWeek runs is not a plan this method writes." }
        val testDistance = anchorDistance(goalDistanceM)
        val trial = Ladders.timeTrial(testDistance)
        val target = Ladders.targetRun(goalDistanceM, goalPaceSecPerKm)

        val sessions = listOf(
            Ladders.easy(30),
            Ladders.easy(30, 4),
            Ladders.easy(35),
            trial,
            target,
        ).distinctBy { it.id }

        return Plan(
            schemaVersion = PlanJson.SUPPORTED_VERSION,
            id = id,
            name = name,
            subtitle = subtitle,
            description = "Written by steady create, following docs/plan-method.md: one theme " +
                "per six-week block, a gate written down before the block starts, and the " +
                "next block authored at that gate from the check-up you just ran.",
            author = author,
            createdOn = createdOn,
            goal = Goal(
                distanceM = goalDistanceM,
                paceSecPerKm = goalPaceSecPerKm,
                targetSec = goalDistanceM * goalPaceSecPerKm / 1000,
                statement = "Run ${Ladders.label(goalDistanceM)} in under " +
                    "${formatTime(goalDistanceM * goalPaceSecPerKm / 1000)} - an average of " +
                    "${formatTime(goalPaceSecPerKm)} per kilometre.",
            ),
            anchor = Anchor(
                testId = trial.id,
                fallbackTestSec = anchorTestSec,
                zones = standardZones(goalPaceSecPerKm),
            ),
            tests = listOf(
                TestDef(
                    id = trial.id,
                    name = "${Ladders.label(testDistance)} check-up",
                    kind = TestKind.TIME_TRIAL,
                    distanceM = testDistance,
                    anchors = true,
                    sessionId = trial.id,
                    rules = listOf(
                        "Same flat route every time. Measure it once and keep it.",
                        "Two easy days before. No leg day in the preceding 48 hours.",
                        "Not in the heat of the day, and not into a headwind if you can help it.",
                        "Run the second half no slower than the first.",
                        "Never on a treadmill.",
                    ),
                ),
                TestDef(
                    id = "target",
                    name = "${Ladders.label(goalDistanceM)} target run",
                    kind = TestKind.TARGET,
                    distanceM = goalDistanceM,
                    sessionId = target.id,
                    rules = listOf(
                        "Flat route, cool part of the day, nothing new on your feet.",
                        "Two full easy days beforehand.",
                        "Start five seconds a kilometre slower than goal pace, not faster.",
                    ),
                ),
            ),
            sessions = sessions,
            phases = listOf(measurePhase(trial.id)),
            notes = standardNotes(runsPerWeek),
        )
    }

    /**
     * Appends the next six-week block.
     *
     * [anchorTestSec] is the check-up you just ran, and it is what the gate is computed
     * from: the expected gain for this block comes off it, rounded to something a person
     * would actually write down.
     *
     * The theme defaults to the next rung of the ladder, because the order is the plan: each
     * one needs the one below it, and jumping to goal pace because the target is exciting is
     * the single most common way a self-written plan ends in a calf tear.
     */
    fun addBlock(
        plan: Plan,
        anchorTestSec: Int,
        runsPerWeek: Int,
        theme: Theme = nextTheme(plan),
        longRunStartMin: Int = suggestedLongRun(plan),
        weeks: Int = 6,
    ): Plan {
        require(weeks == 6) { "The method writes six-week blocks. Anything else is a different method." }
        val trial = plan.anchorTest ?: error("The plan has no anchoring check-up.")
        val blockIndex = plan.trainingPhases.size
        val gainPct = EXPECTED_GAIN_PCT.getOrElse(blockIndex) { EXPECTED_GAIN_PCT.last() }

        val ceiling = longRunCeiling(plan.goal.distanceM)
        val longs = longRunPlan(longRunStartMin, ceiling)
        val rungs = Ladders.rungs(theme)
        val optional = Ladders.easy(30)
        val optionalPickups = Ladders.easy(30, 6)
        val easyBeforeTest = Ladders.easy(30, 4)

        // The gate: a time, and a thing you can do.
        //
        // Usually week five's themed session, which is the longest continuous effort in the
        // block. The easy-base block is the exception: its themed sessions are easy runs, so
        // the capability worth gating on is the long run -- "sixty-five minutes, able to talk
        // at the end" is a real test, and "easy 35 minutes with pickups" is not.
        val peak = if (theme == Theme.EASY_BASE) Ladders.longRun(longs[4]) else rungs[4]
        val gateSec = roundGate(anchorTestSec * (1 - gainPct / 100.0))

        // The last block of a plan ends with the thing the plan is for, not with another
        // check-up. Without this the target run is a session the plan defines and never
        // schedules -- which validates, and means the plan can never be finished.
        val racing = theme == Theme.SPECIFIC
        val taper = Ladders.goalReps(2, 1000, 180)
        val target = plan.tests.firstOrNull { it.kind == TestKind.TARGET }

        val newSessions = buildList {
            addAll(longs.map(Ladders::longRun))
            addAll(rungs)
            add(optional)
            add(optionalPickups)
            add(easyBeforeTest)
            if (racing) add(taper)
        }.distinctBy { it.id }.filter { it.id !in plan.sessionsById }

        val id = "b${blockIndex + 1}"
        val gateNote = "The gate session. Complete it as written."
        val weeksOut = (0..4).map { i ->
            Week(
                id = "${id}w${i + 1}",
                kind = if (i == 3) WeekKind.RESET else WeekKind.BUILD,
                label = if (i == 3) "Reset week" else null,
                slots = slots(
                    longId = Ladders.longRun(longs[i]).id,
                    hardId = rungs[i].id,
                    // Never the same session twice in a week. In an easy-base block the
                    // themed session is itself an easy run, so the third slot has to be the
                    // plain one or the week reads as a copy-paste mistake.
                    easyId = when {
                        rungs[i].id == optionalPickups.id -> optional.id
                        rungs[i].id == optional.id -> optionalPickups.id
                        i % 2 == 0 -> optionalPickups.id
                        else -> optional.id
                    },
                    runsPerWeek = runsPerWeek,
                    note = if (i == 4 && theme != Theme.EASY_BASE) gateNote else null,
                    longNote = if (i == 4 && theme == Theme.EASY_BASE) gateNote else null,
                ),
            )
        } + if (racing && target != null) {
            Week(
                id = "${id}w6",
                kind = WeekKind.TAPER,
                label = "Taper and target",
                slots = listOf(
                    Slot(
                        session = taper.id,
                        priority = 2,
                        note = "Early in the week, then two full easy days.",
                    ),
                    Slot(
                        session = target.sessionId,
                        priority = 1,
                        note = "Flat route, cool part of the day, nothing new on your feet.",
                    ),
                ),
            )
        } else {
            Week(
                id = "${id}w6",
                kind = WeekKind.TEST,
                label = "Check-up week",
                slots = buildList {
                    add(Slot(session = easyBeforeTest.id, priority = 2))
                    add(Slot(session = trial.sessionId, priority = 1, note = "Two easy days before this."))
                    if (runsPerWeek >= 3) {
                        add(Slot(session = Ladders.longRun(longs[0]).id, priority = 3, optional = true))
                    }
                },
            )
        }

        val phase = Phase(
            id = id,
            name = themeName(theme),
            theme = theme,
            intent = themeIntent(theme),
            outcome = Outcome(
                headline = themeOutcome(theme, peak),
                markers = if (racing && target != null) {
                    listOf(
                        Marker("Target", "${Ladders.label(target.distanceM)} under ${formatTime(plan.goal.target)}"),
                        Marker(
                            "On the day",
                            "first kilometre at ${formatTime(plan.goal.paceSecPerKm + 5)}, not faster",
                        ),
                        Marker("Next", "a new target is a new plan"),
                    )
                } else {
                    listOf(
                        Marker("Check-up", "under ${formatTime(gateSec)}"),
                        Marker("Expected gain", "about ${gainPct.toInt()}% off ${formatTime(anchorTestSec)}"),
                        Marker("Long run", "${longs.max()} minutes at the peak"),
                    )
                },
                expectedTestSec = if (racing) {
                    listOf(plan.goal.target - 90, plan.goal.target - 1)
                } else {
                    listOf(gateSec - 30, gateSec)
                },
            ),
            runsPerWeek = RunsPerWeek(min = runsPerWeek, max = runsPerWeek + 1),
            weeks = weeksOut,
            gate = Gate(
                // No tolerance on the target itself: a second over is a second over, and
                // the whole plan was written to make it comfortable rather than close.
                tolerancePct = if (racing) 0.0 else 2.0,
                criteria = if (racing && target != null) {
                    listOf(
                        TestCriterion(
                            test = target.id,
                            maxSec = plan.goal.target - 1,
                            label = "${Ladders.label(target.distanceM)} under " +
                                formatTime(plan.goal.target),
                        ),
                        MinSessionsCriterion(
                            count = runsPerWeek * 5,
                            label = "At least ${runsPerWeek * 5} runs in the block",
                        ),
                    )
                } else {
                    listOf(
                        TestCriterion(
                            test = trial.id,
                            maxSec = gateSec,
                            label = "${Ladders.label(trial.distanceM)} under ${formatTime(gateSec)}",
                        ),
                        SessionCriterion(session = peak.id, label = "${peak.title}, completed"),
                        MinSessionsCriterion(
                            count = runsPerWeek * 5,
                            label = "At least ${runsPerWeek * 5} runs in the block",
                        ),
                    )
                },
                onMiss = OnMiss(
                    repeatWeeks = listOf("${id}w4", "${id}w5", "${id}w6"),
                    maxExtensions = 2,
                    onExhausted = OnExhausted(
                        message = "Two blocks without the expected gain is a message, not a " +
                            "programming problem. In order of likelihood: easy runs are not " +
                            "easy, not enough runs, sleep, food, the gym is eating the running.",
                    ),
                ),
            ),
        )

        return plan.copy(
            sessions = plan.sessions + newSessions,
            phases = plan.phases + phase,
        )
    }

    // --------------------------------------------------------------- suggestions

    /** The next rung of the ladder, or the last one again once the ladder runs out. */
    fun nextTheme(plan: Plan): Theme =
        THEME_ORDER.getOrElse(plan.trainingPhases.size) { Theme.SPECIFIC }

    /**
     * Where the long run should start in the next block.
     *
     * Five minutes under the previous block's peak, so the first week is a step back rather
     * than a step up -- the first week of a block should never be the hardest thing you have
     * done. Forty minutes for a first block, which almost anybody can do.
     */
    fun suggestedLongRun(plan: Plan): Int {
        val previous = plan.sessions
            .filter { it.id.startsWith("l") && it.id.drop(1).all(Char::isDigit) }
            .mapNotNull { it.id.drop(1).toIntOrNull() }
            .maxOrNull()
            ?: return 40
        return (previous - 5).coerceAtLeast(40).coerceAtMost(longRunCeiling(plan.goal.distanceM))
    }

    /** What the gate will ask for, so a creator can show it before anyone commits to it. */
    fun gateFor(anchorTestSec: Int, blockIndex: Int): Int {
        val gain = EXPECTED_GAIN_PCT.getOrElse(blockIndex) { EXPECTED_GAIN_PCT.last() }
        return roundGate(anchorTestSec * (1 - gain / 100.0))
    }

    // ------------------------------------------------------------------ pieces

    /**
     * The long run across six weeks: build, build, build, reset, peak, check-up.
     *
     * Never more than ten minutes in a week, a quarter off in the reset week, and a ceiling
     * the goal actually needs.
     */
    private fun longRunPlan(start: Int, ceiling: Int): List<Int> {
        val s = start.coerceAtMost(ceiling)
        return listOf(
            s,
            (s + 5).coerceAtMost(ceiling),
            (s + 10).coerceAtMost(ceiling),
            roundFive((s * 0.75)).coerceAtLeast(30),
            (s + 15).coerceAtMost(ceiling),
        )
    }

    private fun slots(
        longId: String,
        hardId: String,
        easyId: String,
        runsPerWeek: Int,
        note: String?,
        longNote: String? = null,
    ): List<Slot> = buildList {
        add(Slot(session = longId, priority = 1, note = longNote))
        add(Slot(session = hardId, priority = 2, note = note))
        // The third run is required from three a week upward; at two a week it is the bonus
        // that decides whether a plan takes eight months or eleven.
        add(Slot(session = easyId, priority = 3, optional = runsPerWeek < 3))
        if (runsPerWeek >= 4) {
            add(Slot(session = easyId, priority = 4, optional = true))
        }
    }

    private fun measurePhase(trialSessionId: String) = Phase(
        id = "p0",
        name = "Find out where you actually are",
        theme = Theme.MEASURE,
        intent = "You cannot anchor paces to a guess. Four runs and one check-up, to replace " +
            "an estimate with a number.",
        outcome = Outcome(
            headline = "A check-up time, and a pace card built from it.",
            markers = listOf(
                Marker("Easy pace", "slower than you think, and that is correct"),
                Marker("Cadence", "counted once; changed never, yet"),
            ),
        ),
        runsPerWeek = RunsPerWeek(min = 2, max = 3),
        weeks = listOf(
            Week(
                id = "p0w1",
                kind = WeekKind.BUILD,
                label = "Week 1 - slower than you think",
                slots = listOf(
                    Slot(
                        session = "e30",
                        priority = 1,
                        note = "Deliberately slower than your normal pace. Find the speed " +
                            "where full sentences are easy.",
                    ),
                    Slot(session = "e30p4", priority = 2),
                ),
            ),
            Week(
                id = "p0w2",
                kind = WeekKind.TEST,
                label = "Week 2 - the baseline",
                slots = listOf(
                    Slot(session = "e35", priority = 2),
                    Slot(session = trialSessionId, priority = 1, note = "Read the rules first."),
                ),
            ),
        ),
    )

    /**
     * The four offsets from the method, and goal pace, which does not move.
     *
     * Offsets rather than paces: that is what lets one check-up re-price every session in
     * the plan at once, and it is the whole reason the anchor exists.
     */
    private fun standardZones(goalPaceSecPerKm: Int) = listOf(
        Zone(
            key = "walk",
            label = "Walk",
            effort = 1,
            breathTest = "Could sing.",
            purpose = "Recovery between the hard bits, and the way every session starts and ends.",
            untimed = true,
        ),
        Zone(
            key = "easy",
            label = "Easy",
            effort = 2,
            breathTest = "Full sentences, comfortably. If you cannot talk, you are not running easy.",
            purpose = "Four runs in five. This is the engine, and running it too fast is the " +
                "commonest reason a runner stops improving.",
            offsetSecPerKm = listOf(150, 105),
        ),
        Zone(
            key = "steady",
            label = "Steady",
            effort = 3,
            breathTest = "Three or four words at a time. Working, but you could hold it for 40 minutes.",
            purpose = "Teaching the body to clear the effort while it is still working.",
            offsetSecPerKm = listOf(50, 35),
        ),
        Zone(
            key = "fast",
            label = "Fast",
            effort = 4,
            breathTest = "A word or two. The last rep should feel like the first one did.",
            purpose = "Raising the ceiling, so that steady gets quicker underneath it.",
            offsetSecPerKm = listOf(-15, -30),
        ),
        Zone(
            key = "goal",
            label = "Goal pace",
            effort = 3,
            breathTest = "The target. Faster is a failed session, not a good one.",
            purpose = "Rehearsing the pace you are aiming at, until it stops feeling like a stretch.",
            absoluteSecPerKm = goalPaceSecPerKm,
        ),
        Zone(
            key = "pickup",
            label = "Pickup",
            effort = 4,
            breathTest = "Twenty seconds quick and relaxed, then walk until your breath is " +
                "fully back. Not a sprint, nothing strained, nothing timed.",
            purpose = "Teaching the legs to turn over quickly. They cost nothing and need no recovery.",
            untimed = true,
        ),
    )

    private fun standardNotes(runsPerWeek: Int) = listOf(
        if (runsPerWeek < 3) {
            "Two runs a week are required; the third is a bonus, and it is the difference " +
                "between this taking eight months and eleven."
        } else {
            "$runsPerWeek runs a week are required. At this frequency the plan is the frequency."
        },
        "One hard session a week, never two. Forty-eight hours between hard efforts.",
        "Eighty per cent of your running is easy, and easy means you can hold a conversation.",
        "Never add distance and intensity in the same week.",
        "Nothing hard inside four days of a check-up.",
        "A missed week is not made up. Two weeks off means repeating the reset week first.",
        "Sharp or one-sided pain ends the session.",
    )

    private fun themeName(theme: Theme) = when (theme) {
        Theme.MEASURE -> "Find out where you actually are"
        Theme.EASY_BASE -> "Build the easy base"
        Theme.STEADY -> "Learn what Steady feels like"
        Theme.SHORT_FAST -> "Add a little speed"
        Theme.GOAL_PACE -> "Make goal pace normal"
        Theme.LONG_GOAL_PACE -> "Stretch the pace out"
        Theme.SPECIFIC -> "Sharpen, taper, and take it"
    }

    private fun themeIntent(theme: Theme) = when (theme) {
        Theme.MEASURE -> "Measure, do not guess."
        Theme.EASY_BASE ->
            "More minutes at genuinely easy effort, and nothing else. This block buys the " +
                "tendon and capillary adaptation everything above it stands on, and it is the " +
                "largest single chunk of the whole plan's improvement."
        Theme.STEADY ->
            "Teach the body to work at an effort it can clear rather than accumulate. In " +
                "absolute terms this block usually moves the check-up more than any other."
        Theme.SHORT_FAST ->
            "Short, fast, fully recovered. Raising the ceiling so Steady, and eventually goal " +
                "pace, sit lower under it."
        Theme.GOAL_PACE ->
            "Every hard session at exactly goal pace; the only thing that changes is how much " +
                "of it. Slower wastes the session, and so does faster."
        Theme.LONG_GOAL_PACE ->
            "Same pace, much more of it. Turns can-hit-it into can-hold-it."
        Theme.SPECIFIC ->
            "The last two per cent is specificity and freshness, not fitness. Meet most of the " +
                "distance at near-goal pace, then arrive rested."
    }

    private fun themeOutcome(theme: Theme, peak: SessionDef) = when (theme) {
        Theme.MEASURE -> "A check-up time, and a pace card built from it."
        Theme.EASY_BASE ->
            "Easy pace drifts 30-60 s/km faster at the same breathing, without you trying."
        Theme.STEADY -> "${peak.title} -- a genuinely different runner from where you started."
        Theme.SHORT_FAST -> "One kilometre at goal pace or quicker, run rather than hoped for."
        Theme.GOAL_PACE -> "${peak.title}, and it should not be heroic."
        Theme.LONG_GOAL_PACE -> "${peak.title}: half the target, at the target pace."
        Theme.SPECIFIC -> "The target run, on a flat course and a cool morning."
    }

    /** Gates are written down, so they are written in numbers a person would write. */
    private fun roundGate(seconds: Double): Int {
        val s = seconds.roundToInt()
        // To the nearest five seconds under a minute, the nearest fifteen above ten minutes.
        val step = if (s > 600) 15 else 5
        return (s / step) * step
    }

    private fun roundFive(value: Double): Int = ((value / 5).roundToInt()) * 5
}
