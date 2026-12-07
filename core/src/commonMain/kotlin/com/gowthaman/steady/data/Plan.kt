package com.gowthaman.steady.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The plan format, as Kotlin.
 *
 * A one-for-one mirror of `schema/plan.schema.json`, including the field names, because the
 * schema is the published contract and this is only a reader of it. If the two drift, the
 * schema wins and this follows -- `PlanFixtureTest` exists to notice.
 *
 * Two shapes here look lax and are deliberate. [Step] is one class with nullable fields
 * rather than a sealed hierarchy, and [Zone] likewise, because in both cases the schema
 * expresses the real constraint (`if kind == repeat then times and steps are required`) and
 * a sealed hierarchy here would only be a second, slightly different opinion about it. What
 * the schema cannot express -- that a slot's session id actually exists -- is checked in
 * [PlanJson] instead.
 *
 * Nothing in this file holds progress, a date, or a cursor. A plan says what to do; the log
 * says what happened; where you are is computed by folding one over the other.
 */
@Serializable
data class Plan(
    val schemaVersion: Int,
    val id: String,
    val name: String,
    val subtitle: String? = null,
    val description: String? = null,
    val author: String? = null,
    val createdOn: String? = null,
    val units: PlanUnits = PlanUnits(),
    val goal: Goal,
    val anchor: Anchor,
    val tests: List<TestDef>,
    val sessions: List<SessionDef>,
    val phases: List<Phase>,
    val supersedes: String? = null,
    val notes: List<String> = emptyList(),
) {
    /** By id, for the hundred lookups a fold does. Built once. */
    val sessionsById: Map<String, SessionDef> by lazy { sessions.associateBy { it.id } }
    val testsById: Map<String, TestDef> by lazy { tests.associateBy { it.id } }
    val phasesById: Map<String, Phase> by lazy { phases.associateBy { it.id } }

    fun session(id: String): SessionDef? = sessionsById[id]
    fun test(id: String): TestDef? = testsById[id]

    /** The test whose results re-price the pace card. */
    val anchorTest: TestDef? get() = testsById[anchor.testId]

    /** The training phases: everything that is not there purely to take a baseline. */
    val trainingPhases: List<Phase> get() = phases.filter { it.theme != Theme.MEASURE }

    /**
     * How the plan documents number a phase: a measuring phase is 0, training phases 1..n.
     *
     * Not the list index. "Phase 0 - find out where you actually are" is how the plan was
     * written and how the field card prints it, and an app that called it phase 1 would be
     * contradicting the paper the runner has in their pocket.
     */
    fun displayNumber(phase: Phase): Int =
        if (phase.theme == Theme.MEASURE) 0
        else trainingPhases.indexOfFirst { it.id == phase.id } + 1
}

/** Named for the schema's `units` field. The constants live in [Units]. */
@Serializable
data class PlanUnits(val distance: String = Units.KM)

@Serializable
data class Goal(
    val distanceM: Int,
    val paceSecPerKm: Int,
    val targetSec: Int? = null,
    val statement: String,
    val withinMonths: WithinMonths? = null,
) {
    /** The carried value when there is one, computed when there is not. */
    val target: Int get() = targetSec ?: (distanceM * paceSecPerKm / 1000)
}

@Serializable
data class WithinMonths(val optimistic: Double? = null, val likely: Double? = null)

@Serializable
data class Anchor(
    val testId: String,
    val fallbackTestSec: Int,
    val zones: List<Zone>,
)

@Serializable
data class Zone(
    val key: String,
    val label: String,
    val effort: Int? = null,
    val breathTest: String? = null,
    /**
     * What the effort is for, in one sentence a person reads once and keeps.
     *
     * The breath test says how to hit the effort; this says why it exists. Carried in the
     * plan rather than hard-coded in the app because a plan is free to use a word
     * differently -- a half-marathon plan's steady work is not doing quite the same job as
     * a 10K plan's.
     */
    val purpose: String? = null,
    /** [slower end, faster end] in seconds per km, relative to the anchor test pace. */
    val offsetSecPerKm: List<Int>? = null,
    /** A pace that does not move when the anchor does -- goal pace. */
    val absoluteSecPerKm: Int? = null,
    val untimed: Boolean = false,
)

@Serializable
data class TestDef(
    val id: String,
    val name: String,
    val kind: TestKind,
    val distanceM: Int,
    val anchors: Boolean = false,
    val sessionId: String,
    val rules: List<String> = emptyList(),
)

@Serializable
enum class TestKind {
    /** Run it as fast as you can hold. Re-anchors the card. */
    @SerialName("timeTrial") TIME_TRIAL,

    /** A controlled effort inside an ordinary session, proving a capability. */
    @SerialName("benchmark") BENCHMARK,

    /** The plan's goal itself. */
    @SerialName("target") TARGET,
}

@Serializable
data class SessionDef(
    val id: String,
    val title: String,
    val kind: SessionKind,
    val intent: String? = null,
    val steps: List<Step>,
    /** Advisory. The app computes its own from the timeline rather than trusting this. */
    val expectedMin: Int? = null,
)

@Serializable
enum class SessionKind {
    @SerialName("easy") EASY,
    @SerialName("long") LONG,
    @SerialName("steady") STEADY,
    @SerialName("fast") FAST,
    @SerialName("goal") GOAL,
    @SerialName("test") TEST,
    @SerialName("rest") REST,
}

@Serializable
data class Step(
    val kind: StepKind,
    val label: String? = null,
    val durationSec: Int? = null,
    val distanceM: Int? = null,
    val zone: String? = null,
    /** Shifts this step off its zone. Negative is faster. "Goal pace minus five." */
    val paceOffsetSec: Int = 0,
    val cue: String? = null,
    val times: Int? = null,
    val steps: List<Step> = emptyList(),
    val count: Int? = null,
)

@Serializable
enum class StepKind {
    @SerialName("walk") WALK,
    @SerialName("run") RUN,
    @SerialName("recover") RECOVER,
    @SerialName("pickups") PICKUPS,
    @SerialName("repeat") REPEAT,
    @SerialName("free") FREE,
}

@Serializable
data class Phase(
    val id: String,
    val name: String,
    val theme: Theme,
    val intent: String,
    val outcome: Outcome,
    val runsPerWeek: RunsPerWeek? = null,
    val weeks: List<Week>,
    val gate: Gate? = null,
) {
    fun week(id: String): Week? = weeks.firstOrNull { it.id == id }
}

@Serializable
enum class Theme {
    @SerialName("measure") MEASURE,
    @SerialName("easy-base") EASY_BASE,
    @SerialName("steady") STEADY,
    @SerialName("short-fast") SHORT_FAST,
    @SerialName("goal-pace") GOAL_PACE,
    @SerialName("long-goal-pace") LONG_GOAL_PACE,
    @SerialName("specific") SPECIFIC,
}

@Serializable
data class Outcome(
    val headline: String,
    val markers: List<Marker> = emptyList(),
    val expectedTestSec: List<Int>? = null,
)

@Serializable
data class Marker(val label: String, val value: String)

@Serializable
data class RunsPerWeek(val min: Int? = null, val max: Int? = null)

@Serializable
data class Week(
    val id: String,
    val kind: WeekKind,
    val label: String? = null,
    val slots: List<Slot>,
) {
    /** A week is finished when its required slots are. The optional one is a bonus. */
    val required: List<Slot> get() = slots.filter { !it.optional }

    /** Array order is the suggested sequence; priority is what survives a short week. */
    val byPriority: List<Slot> get() = slots.sortedBy { it.priority }
}

@Serializable
enum class WeekKind {
    @SerialName("build") BUILD,
    @SerialName("reset") RESET,
    @SerialName("test") TEST,
    @SerialName("taper") TAPER,
}

@Serializable
data class Slot(
    val session: String,
    val priority: Int,
    val optional: Boolean = false,
    val note: String? = null,
)

@Serializable
data class Gate(
    val tolerancePct: Double = 2.0,
    val criteria: List<Criterion>,
    val onMiss: OnMiss? = null,
)

/**
 * Discriminated on "type", which is kotlinx-serialization's default, so the schema's
 * `{"type": "test", ...}` needs no extra configuration to read.
 */
@Serializable
sealed interface Criterion {
    val label: String?
}

@Serializable
@SerialName("test")
data class TestCriterion(
    val test: String,
    val maxSec: Int,
    override val label: String? = null,
) : Criterion

@Serializable
@SerialName("session-completed")
data class SessionCriterion(
    val session: String,
    override val label: String? = null,
) : Criterion

@Serializable
@SerialName("min-sessions")
data class MinSessionsCriterion(
    val count: Int,
    override val label: String? = null,
) : Criterion

@Serializable
data class OnMiss(
    val action: MissAction = MissAction.EXTEND,
    val repeatWeeks: List<String> = emptyList(),
    val maxExtensions: Int = 2,
    val onExhausted: OnExhausted? = null,
)

@Serializable
enum class MissAction {
    @SerialName("extend") EXTEND,
    @SerialName("advance") ADVANCE,
    @SerialName("stepBack") STEP_BACK,
}

@Serializable
data class OnExhausted(
    val action: ExhaustedAction? = null,
    val message: String? = null,
)

@Serializable
enum class ExhaustedAction {
    @SerialName("diagnose") DIAGNOSE,
    @SerialName("stepBack") STEP_BACK,
    @SerialName("advance") ADVANCE,
}
