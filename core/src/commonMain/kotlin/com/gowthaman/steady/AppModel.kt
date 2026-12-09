package com.gowthaman.steady

import com.gowthaman.steady.data.DocumentStore
import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.InstalledPlan
import com.gowthaman.steady.data.KeyValueStore
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Plans
import com.gowthaman.steady.data.Repo
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.data.newRowId
import com.gowthaman.steady.data.nowMillis
import com.gowthaman.steady.data.today
import com.gowthaman.steady.logic.Advisor
import com.gowthaman.steady.logic.Dashboard
import com.gowthaman.steady.logic.Dashboards
import com.gowthaman.steady.logic.PlanState
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.SlotRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/**
 * The whole app, as state.
 *
 * Every screen reads from these flows and calls these functions; none of them touches a
 * file, a repository or the fold. That boundary is what lets the same screens run on a
 * second platform later, and what lets the CLI and the app agree about what "next" means --
 * both end up in the same [PlanStates.of].
 *
 * One rule runs through all of it: a mutation writes a row and then re-reads the folder.
 * Nothing is updated in place and no state is patched optimistically, because the folder is
 * shared with a sync client and with Uncomplicated, and the only version of the truth worth
 * showing is the one that is actually on disk.
 */
class AppModel(
    private val prefs: KeyValueStore,
    private val openStore: (String) -> DocumentStore?,
    private val scope: CoroutineScope,
    private val clock: () -> LocalDate = ::today,
) {

    enum class Status {
        /** No folder chosen yet. The first screen is the picker. */
        NO_FOLDER,

        /** Reading. Held behind the splash on Android, briefly. */
        LOADING,

        /** A folder with a readable plan in it. */
        READY,

        /** A folder we cannot read, or whose only plan file is broken. */
        UNREADABLE,
    }

    private val _status = MutableStateFlow(Status.LOADING)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _folder = MutableStateFlow(prefs.getString(KEY_FOLDER))
    val folder: StateFlow<String?> = _folder.asStateFlow()

    private val _installed = MutableStateFlow<List<InstalledPlan>>(emptyList())
    val installed: StateFlow<List<InstalledPlan>> = _installed.asStateFlow()

    private val _log = MutableStateFlow(Log())
    val log: StateFlow<Log> = _log.asStateFlow()

    private val _plan = MutableStateFlow<Plan?>(null)
    val plan: StateFlow<Plan?> = _plan.asStateFlow()

    private val _state = MutableStateFlow<PlanState?>(null)
    val state: StateFlow<PlanState?> = _state.asStateFlow()

    private val _dashboard = MutableStateFlow<Dashboard?>(null)
    val dashboard: StateFlow<Dashboard?> = _dashboard.asStateFlow()

    /**
     * What today is for: run this, or rest and this is next.
     *
     * Separate from [state] because it answers a different question. The fold says what the
     * next unfinished session is; this says whether today is the day for it.
     */
    private val _advice = MutableStateFlow<Advisor.Advice?>(null)
    val advice: StateFlow<Advisor.Advice?> = _advice.asStateFlow()

    /**
     * Whether to keep what is next in the notification shade.
     *
     * Device-local, like the folder: a notification is a property of this phone, not of the
     * training, so it has no business in a synced file.
     */
    private val _nudges = MutableStateFlow(prefs.getString(KEY_NUDGES) == "true")
    val nudges: StateFlow<Boolean> = _nudges.asStateFlow()

    /** The last thing worth telling the user. Cleared once shown. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var repo: Repo? = null

    init {
        refresh()
    }

    // ------------------------------------------------------------------ folder

    fun useFolder(token: String) {
        prefs.putString(KEY_FOLDER, token)
        _folder.value = token
        refresh()
    }

    fun forgetFolder() {
        prefs.putString(KEY_FOLDER, null)
        _folder.value = null
        repo = null
        _installed.value = emptyList()
        _plan.value = null
        _state.value = null
        _dashboard.value = null
        _advice.value = null
        _log.value = Log()
        _status.value = Status.NO_FOLDER
    }

    /**
     * Re-reads the folder.
     *
     * Called on every resume, not only on a change: edits made from a laptop, or pulled in
     * by a sync client while the app sat in the background, should be there when you look.
     */
    fun refresh() {
        val token = _folder.value
        if (token == null) {
            _status.value = Status.NO_FOLDER
            return
        }
        scope.launch {
            _status.value = Status.LOADING
            val loaded = withContext(Dispatchers.Default) { read(token) }
            if (loaded == null) {
                _status.value = Status.UNREADABLE
                return@launch
            }
            _installed.value = loaded.installed
            _log.value = loaded.log
            _plan.value = loaded.plan
            _state.value = loaded.state
            _dashboard.value = loaded.dashboard
            _advice.value = loaded.advice
            _status.value = if (loaded.plan == null && loaded.installed.any { it.plan == null }) {
                Status.UNREADABLE
            } else {
                Status.READY
            }
        }
    }

    private class Loaded(
        val installed: List<InstalledPlan>,
        val log: Log,
        val plan: Plan?,
        val state: PlanState?,
        val dashboard: Dashboard?,
        val advice: Advisor.Advice,
    )

    private fun read(token: String): Loaded? {
        val store = openStore(token) ?: return null
        val r = Repo(store)
        repo = r
        val installed = runCatching { r.plans() }.getOrNull() ?: return null
        val log = runCatching { r.log() }.getOrElse { Log() }
        val plan = Plans.active(installed.mapNotNull { it.plan }, log.events)
        val state = plan?.let { PlanStates.of(it, log) }
        return Loaded(
            installed = installed,
            log = log,
            plan = plan,
            state = state,
            dashboard = if (plan != null && state != null) {
                Dashboards.of(plan, log, state, clock())
            } else {
                null
            },
            advice = Advisor.advise(state, log, clock()),
        )
    }

    fun setNudges(on: Boolean) {
        prefs.putString(KEY_NUDGES, if (on) "true" else "false")
        _nudges.value = on
    }

    // ------------------------------------------------------------------ notice

    fun say(message: String) {
        _notice.value = message
    }

    fun noticeShown() {
        _notice.value = null
    }

    // ---------------------------------------------------------------- logging

    /**
     * Logs a run, and says where it went.
     *
     * [target] null means an extra: a run that counts towards the month and advances
     * nothing. The default is wherever the current week would put it, which is never a
     * check-up -- see [PlanState.nextTarget].
     */
    fun logRun(
        distanceKm: Double,
        durationSec: Int,
        date: LocalDate = clock(),
        felt: Int = 0,
        notes: String = "",
        status: LinkStatus = LinkStatus.DONE,
        target: SlotRef? = state.value?.nextTarget(),
        asExtra: Boolean = false,
    ) {
        val r = repo ?: return
        val planId = _plan.value?.id
        mutate {
            val run = RunEntry(
                id = newRowId(),
                date = date,
                activity = Units.RUN,
                durationSec = durationSec,
                distance = distanceKm,
                distUnit = Units.KM,
                notes = notes,
                loggedAt = nowMillis(),
            )
            r.addRun(run)

            val slot = if (asExtra) null else target
            if (slot != null && planId != null) {
                r.addLink(
                    SlotLink(
                        id = newRowId(),
                        date = date,
                        runId = run.id,
                        planId = planId,
                        phaseId = slot.phaseId,
                        weekId = slot.weekId,
                        sessionId = slot.sessionId,
                        status = status,
                        felt = felt,
                        notes = notes,
                        loggedAt = nowMillis(),
                    )
                )
            }
        }
    }

    /** Attaches a run already in the folder -- one logged in Uncomplicated -- to a slot. */
    fun attachRun(runId: String, target: SlotRef, status: LinkStatus = LinkStatus.DONE, felt: Int = 0) {
        val r = repo ?: return
        val planId = _plan.value?.id ?: return
        val run = _log.value.runsById[runId] ?: return
        mutate {
            r.addLink(
                SlotLink(
                    id = newRowId(),
                    date = run.date,
                    runId = runId,
                    planId = planId,
                    phaseId = target.phaseId,
                    weekId = target.weekId,
                    sessionId = target.sessionId,
                    status = status,
                    felt = felt,
                    loggedAt = nowMillis(),
                )
            )
        }
    }

    /**
     * Records a check-up, which re-prices every pace in the plan.
     *
     * Writes the run too: a check-up is a run, and leaving it out of the cardio file would
     * make the month's count wrong.
     */
    fun logTest(
        testId: String,
        durationSec: Int,
        date: LocalDate = clock(),
        valid: Boolean = true,
        notes: String = "",
        felt: Int = 0,
    ) {
        val r = repo ?: return
        val plan = _plan.value ?: return
        val def = plan.test(testId) ?: return
        val target = state.value?.testTarget(testId)
        mutate {
            val run = RunEntry(
                id = newRowId(),
                date = date,
                activity = Units.RUN,
                durationSec = durationSec,
                distance = def.distanceM / 1000.0,
                distUnit = Units.KM,
                notes = listOf(def.name, notes).filter { it.isNotBlank() }.joinToString(" - "),
                loggedAt = nowMillis(),
            )
            r.addRun(run)
            r.addTest(
                TestResult(
                    id = newRowId(),
                    date = date,
                    planId = plan.id,
                    testId = testId,
                    distanceM = def.distanceM,
                    durationSec = durationSec,
                    valid = valid,
                    notes = notes,
                    loggedAt = nowMillis(),
                )
            )
            if (target != null) {
                r.addLink(
                    SlotLink(
                        id = newRowId(),
                        date = date,
                        runId = run.id,
                        planId = plan.id,
                        phaseId = target.phaseId,
                        weekId = target.weekId,
                        sessionId = target.sessionId,
                        status = LinkStatus.DONE,
                        felt = felt,
                        notes = notes,
                        loggedAt = nowMillis(),
                    )
                )
            }
        }
    }

    /** Passes over a session without running it. Completes the week; is not a run. */
    fun skip(sessionId: String, why: String = "", date: LocalDate = clock()) {
        val r = repo ?: return
        val plan = _plan.value ?: return
        val week = state.value?.currentWeek ?: return
        val slot = week.slots.firstOrNull { it.session.id == sessionId && !it.satisfied } ?: return
        mutate {
            r.addLink(
                SlotLink(
                    id = newRowId(),
                    date = date,
                    runId = "",
                    planId = plan.id,
                    phaseId = week.occurrence.phase.id,
                    weekId = week.week.id,
                    sessionId = slot.session.id,
                    status = LinkStatus.SKIPPED,
                    notes = why,
                    loggedAt = nowMillis(),
                )
            )
        }
    }

    // ------------------------------------------------------------------- gate

    /**
     * Records the decision at a gate.
     *
     * Not derived, deliberately: "missed by 1.8%, advance anyway" and "missed by 6%, repeat
     * three weeks" are both correct readings of the same log, so which one happened is a
     * choice somebody made and it gets written down.
     */
    fun decide(advance: Boolean, date: LocalDate = clock()) {
        val r = repo ?: return
        val plan = _plan.value ?: return
        val phase = state.value?.currentPhase?.phase ?: return
        mutate {
            r.addEvent(
                PlanEvent(
                    id = newRowId(),
                    date = date,
                    planId = plan.id,
                    phaseId = phase.id,
                    kind = if (advance) EventKind.ADVANCE else EventKind.EXTEND,
                    loggedAt = nowMillis(),
                )
            )
        }
    }

    // ------------------------------------------------------------------ plans

    /**
     * A plan file handed to the app from outside, waiting to be accepted or turned down.
     *
     * Opening a file is somebody saying "look at this", not "replace what I am doing". The
     * file could be a plan they wrote, one a friend sent, or the same plan they are already
     * running -- and installing it silently would, in the last two cases, quietly switch the
     * plan underneath somebody mid-phase. So the parse happens immediately and the decision
     * waits here until it is answered.
     */
    data class Offered(
        val text: String,
        val plan: Plan?,
        val problems: List<String> = emptyList(),
    )

    // Deliberately only those three. Whether this plan replaces one already in the folder,
    // and whether there is a folder at all, are both answered where the dialog is drawn
    // rather than captured here: a file opened from outside arrives while the app is still
    // reading the folder, so anything worked out at this moment is worked out from an empty
    // one. The dialog was silently missing its "you already have this plan" line for exactly
    // that reason.

    private val _offered = MutableStateFlow<Offered?>(null)
    val offered: StateFlow<Offered?> = _offered.asStateFlow()

    /**
     * Takes the contents of a file somebody opened, and asks about it rather than acting.
     *
     * Called from the platform's file-opening entry point -- an `ACTION_VIEW` intent on
     * Android. The text is parsed here so that a file which is not a plan is turned down on
     * the spot, with the validator's own reasons, instead of being accepted and then found
     * to be broken on the next screen.
     */
    fun offerPlan(text: String) {
        if (text.isBlank()) {
            _offered.value = Offered(text, null, listOf("The file is empty."))
            return
        }
        _offered.value = when (val parsed = PlanJson.parse(text)) {
            is Parsed.Failed -> Offered(text, null, parsed.problems)
            is Parsed.Ok -> Offered(text = text, plan = parsed.value)
        }
    }

    /** Installs the offered plan. [use] also makes it the plan you are running. */
    fun acceptOffered(use: Boolean) {
        val offer = _offered.value ?: return
        val plan = offer.plan ?: return
        val r = repo ?: return
        mutate {
            r.installPlan(plan, offer.text)
            if (use) r.activatePlan(plan, clock(), "imported")
        }
        say(if (use) "Now running ${plan.name}" else "${plan.name} added. You are still on your own plan.")
        _offered.value = null
    }

    fun dismissOffered() {
        _offered.value = null
    }

    /** Validates a plan file's text and installs it. Returns the problems, if any. */
    fun importPlan(text: String): List<String> {
        val r = repo ?: return listOf("No folder chosen yet.")
        return when (val parsed = PlanJson.parse(text)) {
            is Parsed.Failed -> parsed.problems
            is Parsed.Ok -> {
                mutate {
                    r.installPlan(parsed.value, text)
                    r.activatePlan(parsed.value, clock(), "imported")
                }
                say("Added ${parsed.value.name}")
                emptyList()
            }
        }
    }

    fun archivePlan(planId: String) {
        val r = repo ?: return
        val plan = _installed.value.mapNotNull { it.plan }.firstOrNull { it.id == planId } ?: return
        mutate { r.archivePlan(plan, clock()) }
        say("${plan.name} archived. Its history stays in the folder.")
    }

    /** Brings an archived plan back, or makes an older one the current one again. */
    fun activatePlan(planId: String) {
        val r = repo ?: return
        val plan = _installed.value.mapNotNull { it.plan }.firstOrNull { it.id == planId } ?: return
        mutate { r.activatePlan(plan, clock()) }
        say("Now running ${plan.name}")
    }

    /**
     * Deletes a plan, its links, its check-ups and its decisions. Keeps the runs.
     *
     * The runs happened; the plan did not. Irreversible, which is why the screen that calls
     * this asks twice and offers archiving instead.
     */
    fun deletePlan(planId: String) {
        val r = repo ?: return
        val name = _installed.value.mapNotNull { it.plan }.firstOrNull { it.id == planId }?.name ?: planId
        mutate { r.deletePlan(planId) }
        say("$name deleted. Your runs are still in the folder.")
    }

    fun archivedIds(): Set<String> = Plans.archivedIds(_log.value.events)

    // ----------------------------------------------------------------- helper

    /** Write, then re-read. Never patch state in place -- the folder is shared. */
    private fun mutate(write: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.Default) { runCatching(write) }
                .exceptionOrNull()
                ?.let { _notice.value = it.message ?: "Could not write to the folder." }
            refresh()
        }
    }

    private companion object {
        const val KEY_FOLDER = "folder"
        const val KEY_NUDGES = "nudges"
    }
}
