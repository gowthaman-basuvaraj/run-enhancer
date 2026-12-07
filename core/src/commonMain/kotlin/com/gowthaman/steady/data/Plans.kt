package com.gowthaman.steady.data

/**
 * Which of the folder's plans is the one being run, and which have been put away.
 *
 * There is no "active" column and no new event kind for this. A plan's standing is the
 * last thing said about it: installed, or retired. Archiving writes a retire; restoring
 * writes an install; making an older plan current again writes an install too, which is
 * exactly what re-installing means. One rule -- latest wins -- covers all three, and the
 * folder stays a log of decisions rather than a store of state.
 */
object Plans {

    private val standing = setOf(EventKind.INSTALL, EventKind.RETIRE)

    /** The last thing said about each plan, by id. */
    private fun lastWord(events: List<PlanEvent>): Map<String, PlanEvent> =
        events.filter { it.kind in standing }
            .groupBy { it.planId }
            .mapValues { (_, list) -> list.maxByOrNull { it.loggedAt } ?: list.last() }

    /** Plans whose last word was "retired". Their history stays; they just step aside. */
    fun archivedIds(events: List<PlanEvent>): Set<String> =
        lastWord(events).filterValues { it.kind == EventKind.RETIRE }.keys

    fun isArchived(planId: String, events: List<PlanEvent>): Boolean =
        planId in archivedIds(events)

    /**
     * The plan the folder is running.
     *
     * The most recently installed one that has not been retired. A plan file nobody has
     * ever installed -- dropped into the folder by hand -- still counts, because refusing
     * to run it would be pedantry about a row in a CSV.
     */
    fun active(plans: List<Plan>, events: List<PlanEvent>): Plan? {
        if (plans.isEmpty()) return null
        val archived = archivedIds(events)
        val live = plans.filter { it.id !in archived }.ifEmpty { return null }
        val installedAt = lastWord(events)
            .filterValues { it.kind == EventKind.INSTALL }
            .mapValues { (_, e) -> e.loggedAt }
        return live.maxByOrNull { installedAt[it.id] ?: 0L } ?: live.first()
    }

    /** Active first, then the rest by name, then the archived ones. For a list screen. */
    fun ordered(plans: List<Plan>, events: List<PlanEvent>): List<Plan> {
        val archived = archivedIds(events)
        val active = active(plans, events)
        return plans.sortedWith(
            compareBy(
                { it.id in archived },
                { it.id != active?.id },
                { it.name },
            )
        )
    }
}
