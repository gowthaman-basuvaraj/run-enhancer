package com.gowthaman.steady.creator

import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.logic.Creator
import com.gowthaman.steady.logic.PlanBuilder
import java.io.File
import javafx.application.Application
import javafx.geometry.Insets
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.Label
import javafx.scene.control.Tab
import javafx.scene.control.TabPane
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.FileChooser
import javafx.stage.Stage
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * The plan creator, as a window on the machine you write plans on.
 *
 * Six questions on the left, the block that falls out of them on the right, and a button
 * that writes a `.steadyplan` file. The file is the whole output: there is no account, no
 * folder to configure and nothing to install. Send it to the phone however you send files,
 * tap it, and Steady offers to add it.
 *
 * Everything that decides anything is in :core. This file is a form, a preview pane and a
 * file dialog, and that is the point: the web version that may come later replaces exactly
 * this much and nothing else.
 */
class CreatorApp : Application() {

    override fun start(stage: Stage) {
        val tabs = TabPane().apply {
            tabClosingPolicy = TabPane.TabClosingPolicy.UNAVAILABLE
            tabs += Tab("A new plan", NewPlanPane(stage).node)
            tabs += Tab("The next block", NextBlockPane(stage).node)
        }
        stage.title = "Steady — plan creator"
        stage.scene = Scene(tabs, 1100.0, 760.0)
        stage.show()
    }
}

fun main() {
    Application.launch(CreatorApp::class.java)
}

// ----------------------------------------------------------------------- new plan

internal class NewPlanPane(private val stage: Stage, initial: Creator.Draft? = null) {

    private val start = initial ?: Creator.Draft()
    private val goalDistance = field(start.goalDistance)
    private val goalPace = field(start.goalPace)
    private val checkUp = field(start.checkUp)
    private val runsPerWeek = field(start.runsPerWeek)
    private val longRun = field(start.longRun)
    private val id = field(start.id)
    private val name = field(start.name)

    private val helps = LinkedHashMap<String, Label>()
    private val preview = previewArea()
    private val save = Button("Save as a plan file…")
    private var current: Plan? = null

    val node: BorderPane

    init {
        val form = VBox(14.0).apply { padding = Insets(20.0) }
        form.children += heading(
            "A new plan",
            "Six answers. Nothing is written until you say so, and what is written is one " +
                "file you can read.",
        )
        form.children += question("goalDistance", "1. What are you training for?", goalDistance)
        form.children += question("goalPace", "2. At what pace?", goalPace)
        form.children += question("checkUp", "3. Your most recent check-up", checkUp)
        form.children += question("runsPerWeek", "4. Runs a week", runsPerWeek)
        form.children += question("longRun", "5. Long run now, in minutes", longRun)
        form.children += question("id", "6. A short id", id)
        form.children += question("name", "   And a name", name)

        save.isDisable = true
        save.setOnAction { saveCurrent(stage, current) }
        form.children += HBox(10.0, save)

        node = layout(form, preview)
        listOf(goalDistance, goalPace, checkUp, runsPerWeek, longRun, id, name).forEach {
            it.textProperty().addListener { _, _, _ -> refresh() }
        }
        refresh()
    }

    private fun question(key: String, label: String, input: TextField): VBox {
        val help = Label().apply { isWrapText = true; styleClass += "help" }
        helps[key] = help
        return VBox(4.0, Label(label), input, help)
    }

    private fun refresh() {
        val draft = Creator.Draft(
            goalDistance = goalDistance.text,
            goalPace = goalPace.text,
            checkUp = checkUp.text,
            runsPerWeek = runsPerWeek.text,
            longRun = longRun.text,
            id = id.text,
            name = name.text,
        )
        val review = Creator.review(draft, today())
        show(review, helps, preview, save)
        current = review.plan
    }
}

// --------------------------------------------------------------------- next block

/**
 * The block after a check-up: open the plan you are running, type the time you just ran, and
 * the next six weeks are priced from it.
 *
 * The theme is not offered as a choice. The order of the ladder is the method -- each block
 * needs the one below it -- and a creator that lets somebody skip to goal pace because the
 * target is exciting is a creator that writes injuries.
 */
internal class NextBlockPane(private val stage: Stage) {

    private val checkUp = field("")
    private val runsPerWeek = field("3")
    private val longRun = field("")
    private val helps = LinkedHashMap<String, Label>()
    private val preview = previewArea()
    private val opened = Label("No plan open.").apply { isWrapText = true }
    private val save = Button("Save the plan…")
    private var plan: Plan? = null
    private var current: Plan? = null

    val node: BorderPane

    /** Used by the snapshot entry point, which has no file dialog to go through. */
    internal fun load(loaded: Plan, draft: Creator.BlockDraft) {
        plan = loaded
        describeOpened(loaded)
        checkUp.text = draft.checkUp
        runsPerWeek.text = draft.runsPerWeek
        longRun.text = draft.longRun
        refresh()
    }

    init {
        val form = VBox(14.0).apply { padding = Insets(20.0) }
        form.children += heading(
            "The next block",
            "Run at a gate, with the check-up you have just done. It takes the next theme " +
                "off the ladder on its own, because the order is the plan.",
        )
        val open = Button("Open a plan file…").apply { setOnAction { openPlan() } }
        form.children += VBox(6.0, open, opened)
        form.children += question("checkUp", "The check-up you have just run", checkUp)
        form.children += question("runsPerWeek", "Runs a week for this block", runsPerWeek)
        form.children += question("longRun", "Long run now, in minutes", longRun)

        save.isDisable = true
        save.setOnAction { saveCurrent(stage, current) }
        form.children += HBox(10.0, save)

        node = layout(form, preview)
        listOf(checkUp, runsPerWeek, longRun).forEach {
            it.textProperty().addListener { _, _, _ -> refresh() }
        }
    }

    private fun question(key: String, label: String, input: TextField): VBox {
        val help = Label().apply { isWrapText = true; styleClass += "help" }
        helps[key] = help
        return VBox(4.0, Label(label), input, help)
    }

    private fun openPlan() {
        val file = chooser("Open a plan").showOpenDialog(stage) ?: return
        when (val parsed = PlanJson.parse(file.readText())) {
            is Parsed.Failed -> {
                plan = null
                opened.text = "That file is not a usable plan."
                preview.text = parsed.problems.joinToString("\n") { "- $it" }
                save.isDisable = true
            }
            is Parsed.Ok -> {
                plan = parsed.value
                describeOpened(parsed.value)
                refresh()
            }
        }
    }

    private fun describeOpened(loaded: Plan) {
        val blocks = loaded.trainingPhases.size
        val next = Creator.themeLabel(PlanBuilder.nextTheme(loaded))
        opened.text = "${loaded.name} — $blocks blocks so far. Next: $next."
    }

    private fun refresh() {
        val base = plan ?: return
        val review = Creator.reviewBlock(
            base,
            Creator.BlockDraft(
                checkUp = checkUp.text,
                runsPerWeek = runsPerWeek.text,
                longRun = longRun.text,
            ),
        )
        show(review, helps, preview, save)
        current = review.plan
    }
}

// ------------------------------------------------------------------------- shared

private fun field(initial: String) = TextField(initial).apply { prefColumnCount = 14 }

private fun previewArea() = TextArea().apply {
    isEditable = false
    style = "-fx-font-family: 'monospace'"
}

private fun heading(title: String, body: String) = VBox(
    6.0,
    Label(title).apply { style = "-fx-font-size: 18px; -fx-font-weight: bold" },
    Label(body).apply { isWrapText = true; maxWidth = FORM_WIDTH - 40 },
)

/**
 * A fixed column of questions, and the preview taking everything left over.
 *
 * The form is given a width rather than left to share: the preview is monospaced and lines
 * up a week grid and a pace table, so it is the half that has to be wide, and a form that
 * stretches to fill a screen puts a text field a thousand pixels long in front of somebody
 * typing "3".
 */
private const val FORM_WIDTH = 430.0

private fun layout(form: VBox, preview: TextArea): BorderPane {
    form.prefWidth = FORM_WIDTH
    form.minWidth = FORM_WIDTH
    form.maxWidth = FORM_WIDTH
    return BorderPane().apply {
        left = form
        center = VBox(preview).apply {
            padding = Insets(20.0, 20.0, 20.0, 0.0)
            VBox.setVgrow(preview, Priority.ALWAYS)
        }
    }
}

/**
 * Puts a review on screen: what is wrong with each answer, and the block if nothing is.
 *
 * The preview is the same lines `steady create` prints, from the same function, because a
 * creator whose preview disagrees with what it writes is worse than one with no preview.
 */
private fun show(
    review: Creator.Review,
    helps: Map<String, Label>,
    preview: TextArea,
    save: Button,
) {
    review.fields.forEach { f ->
        helps[f.key]?.apply {
            text = f.problem ?: f.help
            style = if (f.ok) "-fx-text-fill: #5a6a6a" else "-fx-text-fill: #a03025"
        }
    }
    val plan = review.plan
    val phase = review.phase
    preview.text = when {
        review.problems.isNotEmpty() -> review.problems.joinToString("\n") { "- $it" }
        plan != null && phase != null ->
            Creator.describe(plan, phase, review.anchorSec).joinToString("\n")
        else -> "Fill in the answers on the left and the block appears here."
    }
    save.isDisable = !review.ready
}

private fun saveCurrent(stage: Stage, plan: Plan?) {
    if (plan == null) return
    val chooser = chooser("Save the plan").apply { initialFileName = Creator.fileName(plan) }
    val file: File = chooser.showSaveDialog(stage) ?: return
    file.writeText(Creator.render(plan))
    Alert(Alert.AlertType.INFORMATION, "Written to ${file.name}.", ButtonType.OK).apply {
        headerText = plan.name
        showAndWait()
    }
}

private fun chooser(title: String) = FileChooser().apply {
    this.title = title
    extensionFilters += FileChooser.ExtensionFilter(
        "Steady plan",
        "*${PlanFile.EXTENSION}",
        "*${PlanFile.LEGACY_EXTENSION}",
    )
}

private fun today(): String =
    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
