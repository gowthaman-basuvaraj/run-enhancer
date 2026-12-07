package com.gowthaman.steady.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Either a value or a list of problems a person can act on.
 *
 * Deliberately not `Result`: a plan that parses can still carry warnings worth printing,
 * and a plan that does not parse has usually broken more than one thing at once. Both the
 * CLI's `validate` and the app's "this file is not usable" message want the whole list.
 */
sealed interface Parsed<out T> {
    data class Ok<T>(val value: T, val warnings: List<String> = emptyList()) : Parsed<T>
    data class Failed(val problems: List<String>) : Parsed<Nothing>
}

/**
 * Reads a plan file, and says why not when it cannot.
 *
 * Two passes, because they catch different things. Deserialization catches the shape -- a
 * missing `goal`, a `kind` that is not one of the seven. [validate] catches everything the
 * shape cannot express, which is mostly references: a slot pointing at a session id that
 * does not exist is perfectly good JSON and a completely broken plan.
 *
 * The parse is lenient about unknown keys and then reports them as warnings. Strict would
 * reject a plan written against a later, additively-extended schema, which the schema
 * explicitly promises not to break; silently ignoring them would hide a typo'd key. A
 * warning is the only answer that is true in both cases.
 */
object PlanJson {

    private val strict = Json { ignoreUnknownKeys = false }

    private val lenient = Json { ignoreUnknownKeys = true }

    /**
     * How a generated plan is written out.
     *
     * encodeDefaults is off, and that is not a style choice. With it on, every leaf step
     * carried `"steps": []` and `"paceOffsetSec": 0`, which the schema rejects twice over --
     * a non-repeat step may not have child steps, and a step list may not be empty. The
     * files parsed back perfectly in Kotlin and would have been refused by anything holding
     * the published schema, which is precisely the disagreement the schema exists to catch.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private val pretty = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = false
        explicitNulls = false
    }

    const val SUPPORTED_VERSION = 1

    fun parse(text: String): Parsed<Plan> {
        var unknownKeyNote: String? = null

        val plan = try {
            strict.decodeFromString(Plan.serializer(), text)
        } catch (strictFailure: Exception) {
            try {
                lenient.decodeFromString(Plan.serializer(), text).also {
                    unknownKeyNote = strictFailure.message?.let { m -> firstLine(m) }
                }
            } catch (failure: Exception) {
                return Parsed.Failed(listOf(failure.message?.let { firstLine(it) } ?: "not a plan file"))
            }
        }

        val problems = validate(plan)
        if (problems.isNotEmpty()) return Parsed.Failed(problems)

        val warnings = ArrayList<String>()
        unknownKeyNote?.let { warnings.add("The file has a field this version does not read: $it") }
        warnings.addAll(inspect(plan))
        return Parsed.Ok(plan, warnings)
    }

    fun render(plan: Plan): String = pretty.encodeToString(Plan.serializer(), plan)

    /**
     * Everything that makes a plan unusable, as sentences rather than codes.
     *
     * Ordered by where it is in the file rather than by severity, because fixing them means
     * working down the file with an editor open.
     */
    fun validate(plan: Plan): List<String> {
        val p = ArrayList<String>()

        if (plan.schemaVersion != SUPPORTED_VERSION) {
            p.add(
                "schemaVersion is ${plan.schemaVersion}; this version reads $SUPPORTED_VERSION."
            )
            // Nothing below can be trusted against an unknown version.
            return p
        }

        // The schema's slug pattern, enforced here too. A generated plan once used "t5 km"
        // as a test id: it passed every referential check and would have been rejected by
        // the schema, which is the one disagreement these two must never have.
        (
            plan.sessions.map { "session" to it.id } +
                plan.tests.map { "test" to it.id } +
                plan.phases.map { "phase" to it.id } +
                plan.phases.flatMap { ph -> ph.weeks.map { "week" to it.id } } +
                plan.anchor.zones.map { "zone" to it.key } +
                listOf("plan" to plan.id)
            ).forEach { (what, id) ->
            if (!SLUG.matches(id)) {
                p.add("The $what id '$id' is not usable: lower case letters, digits and dashes only.")
            }
        }

        duplicates(plan.sessions.map { it.id }).forEach { p.add("Two sessions share the id '$it'.") }
        duplicates(plan.tests.map { it.id }).forEach { p.add("Two tests share the id '$it'.") }
        duplicates(plan.phases.map { it.id }).forEach { p.add("Two phases share the id '$it'.") }
        duplicates(plan.phases.flatMap { ph -> ph.weeks.map { it.id } })
            .forEach { p.add("Two weeks share the id '$it'.") }

        plan.goal.targetSec?.let { carried ->
            val computed = plan.goal.distanceM * plan.goal.paceSecPerKm / 1000
            if (carried != computed) {
                p.add(
                    "goal.targetSec is ${formatTime(carried)} but " +
                        "${plan.goal.distanceM} m at ${formatTime(plan.goal.paceSecPerKm)}/km is " +
                        "${formatTime(computed)}."
                )
            }
        }

        // --- the anchor ---

        val zoneKeys = plan.anchor.zones.map { it.key }.toSet()
        duplicates(plan.anchor.zones.map { it.key })
            .forEach { p.add("Two zones share the key '$it'.") }

        plan.anchor.zones.forEach { z ->
            val ways = listOfNotNull(
                z.offsetSecPerKm?.let { "offsetSecPerKm" },
                z.absoluteSecPerKm?.let { "absoluteSecPerKm" },
                if (z.untimed) "untimed" else null,
            )
            when {
                ways.isEmpty() ->
                    p.add("Zone '${z.key}' says nothing about pace. It needs an offset, an absolute pace, or untimed.")
                ways.size > 1 ->
                    p.add("Zone '${z.key}' sets ${ways.joinToString(" and ")}. It can only be one.")
            }
            z.offsetSecPerKm?.let {
                // Order is not checked: the card sorts the pair, so a plan written with the
                // faster end first still resolves to the same range.
                if (it.size != 2) p.add("Zone '${z.key}' needs exactly two offsets, slower end first.")
            }
        }

        val anchoring = plan.tests.filter { it.anchors }.map { it.id }
        when {
            anchoring.isEmpty() ->
                p.add("No test sets anchors=true, so nothing can price the pace card.")
            anchoring.size > 1 ->
                p.add("More than one test sets anchors=true: ${anchoring.joinToString(", ")}.")
            anchoring.single() != plan.anchor.testId ->
                p.add(
                    "anchor.testId is '${plan.anchor.testId}' but the test with anchors=true " +
                        "is '${anchoring.single()}'."
                )
        }
        if (plan.anchor.testId !in plan.testsById) {
            p.add("anchor.testId '${plan.anchor.testId}' is not a test in this plan.")
        }

        // --- tests ---

        plan.tests.forEach { t ->
            if (t.sessionId !in plan.sessionsById) {
                p.add("Test '${t.id}' points at session '${t.sessionId}', which does not exist.")
            }
        }

        // --- sessions ---

        plan.sessions.forEach { s ->
            if (s.steps.isEmpty()) p.add("Session '${s.id}' has no steps.")
            s.steps.forEachIndexed { i, step -> checkStep(step, "session '${s.id}' step ${i + 1}", zoneKeys, p) }
        }

        // --- phases ---

        plan.phases.forEach { phase ->
            if (phase.weeks.isEmpty()) p.add("Phase '${phase.id}' has no weeks.")

            phase.weeks.forEach { w ->
                val priorities = w.slots.map { it.priority }
                repeatedPriorities(priorities).forEach {
                    p.add("Week '${w.id}' has two slots at priority $it.")
                }
                if (1 !in priorities) {
                    p.add("Week '${w.id}' has no priority-1 slot, so nothing says what to do first.")
                }
                if (w.required.isEmpty()) {
                    p.add("Every slot in week '${w.id}' is optional, so the week can never complete.")
                }
                w.slots.forEach { slot ->
                    if (slot.session !in plan.sessionsById) {
                        p.add("Week '${w.id}' points at session '${slot.session}', which does not exist.")
                    }
                }
            }

            val scheduled = phase.weeks.flatMap { it.slots }.map { it.session }.toSet()

            phase.gate?.let { gate ->
                if (gate.criteria.isEmpty()) p.add("Phase '${phase.id}' has a gate with no criteria.")
                gate.criteria.forEach { c ->
                    when (c) {
                        is TestCriterion -> {
                            val test = plan.testsById[c.test]
                            if (test == null) {
                                p.add("Phase '${phase.id}' gates on test '${c.test}', which does not exist.")
                            } else if (test.sessionId !in scheduled) {
                                // The criterion the fold can never satisfy: a gate asking for a
                                // measurement the phase never schedules the session to take.
                                p.add(
                                    "Phase '${phase.id}' gates on test '${c.test}', but session " +
                                        "'${test.sessionId}' is never scheduled in the phase."
                                )
                            }
                        }
                        is SessionCriterion ->
                            if (c.session !in scheduled) {
                                p.add(
                                    "Phase '${phase.id}' gates on completing '${c.session}', " +
                                        "which the phase never schedules."
                                )
                            }
                        is MinSessionsCriterion ->
                            if (c.count < 1) p.add("Phase '${phase.id}' gates on fewer than one run.")
                    }
                }
                gate.onMiss?.repeatWeeks?.forEach { id ->
                    if (phase.week(id) == null) {
                        p.add("Phase '${phase.id}' would repeat week '$id', which is not in the phase.")
                    }
                }
                gate.onMiss?.let { miss ->
                    if (miss.action == MissAction.EXTEND && miss.repeatWeeks.isEmpty()) {
                        p.add("Phase '${phase.id}' extends on a miss but names no weeks to repeat.")
                    }
                }
            }
        }

        return p
    }

    /** True but survivable. Printed, never fatal. */
    fun inspect(plan: Plan): List<String> {
        val w = ArrayList<String>()

        val scheduled = plan.phases.flatMap { it.weeks }.flatMap { it.slots }.map { it.session }.toSet()
        // The target run is scheduled by the final block, so a plan still being written one
        // block at a time has not got to it yet. That is the normal state of an unfinished
        // plan rather than a mistake in it.
        val targetSessions = plan.tests.filter { it.kind == TestKind.TARGET }.map { it.sessionId }
        val orphans = plan.sessions.map { it.id }
            .filter { it !in scheduled && it !in targetSessions }
        if (orphans.isNotEmpty()) {
            w.add("Never scheduled, so never run: ${orphans.joinToString(", ")}.")
        }
        targetSessions.filter { it !in scheduled }.forEach {
            w.add("The target run is not scheduled yet. The last block of the plan is what schedules it.")
        }

        // A measuring phase has nothing to decide and advances itself, so only a training
        // phase without a gate is worth remarking on.
        plan.phases.dropLast(1)
            .filter { it.gate == null && it.theme != Theme.MEASURE }
            .forEach { w.add("Phase '${it.id}' trains something but has no gate, so nothing decides when it ends.") }

        plan.sessions.filter { it.intent.isNullOrBlank() }.forEach {
            w.add("Session '${it.id}' has no intent. A session you cannot justify in a sentence is hard to trust at week five.")
        }

        return w
    }

    private fun checkStep(step: Step, where: String, zoneKeys: Set<String>, p: MutableList<String>) {
        step.zone?.let {
            if (it !in zoneKeys) p.add("$where uses zone '$it', which the anchor does not define.")
        }
        if (step.kind == StepKind.REPEAT) {
            if ((step.times ?: 0) < 1) p.add("$where is a repeat with no times.")
            if (step.steps.isEmpty()) p.add("$where is a repeat with nothing in it.")
            step.steps.forEachIndexed { i, child ->
                if (child.kind == StepKind.REPEAT) {
                    p.add("$where nests a repeat inside a repeat. One level is enough for any session worth running.")
                } else {
                    checkStep(child, "$where, rep step ${i + 1}", zoneKeys, p)
                }
            }
        } else {
            if (step.steps.isNotEmpty()) p.add("$where is not a repeat but carries child steps.")
            if (step.kind in MEASURED && step.durationSec == null && step.distanceM == null) {
                p.add("$where has neither a duration nor a distance, so it can never end.")
            }
            if (step.kind == StepKind.PICKUPS && (step.count ?: 0) < 1) {
                p.add("$where is a set of pickups with no count.")
            }
        }
    }

    private val MEASURED = setOf(StepKind.WALK, StepKind.RUN, StepKind.RECOVER)

    /** `schema/plan.schema.json`'s slug pattern, kept in step with it by hand. */
    private val SLUG = Regex("^[a-z0-9][a-z0-9-]{0,47}$")

    private fun duplicates(values: List<String>): List<String> =
        values.groupBy { it }.filterValues { it.size > 1 }.keys.sorted()

    // Not an overload of the one above: generics erase, so both would compile to the same
    // JVM signature.
    private fun repeatedPriorities(values: List<Int>): List<Int> =
        values.groupBy { it }.filterValues { it.size > 1 }.keys.sorted()

    private fun firstLine(message: String): String =
        message.lineSequence().first { it.isNotBlank() }.trim()
}
