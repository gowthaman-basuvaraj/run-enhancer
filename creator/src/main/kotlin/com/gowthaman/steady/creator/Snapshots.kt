package com.gowthaman.steady.creator

import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.logic.Creator
import java.io.File
import javafx.application.Application
import javafx.application.Platform
import javafx.embed.swing.SwingFXUtils
import javafx.scene.Scene
import javafx.scene.layout.Pane
import javafx.stage.Stage
import javax.imageio.ImageIO

/**
 * The creator's reference screenshots, taken by the creator.
 *
 * `./gradlew :creator:snapshots`
 *
 * The phone's pictures are taken by driving an emulator, because there is no other way to
 * photograph an app running on a device. There is a better way here: the window can draw
 * itself into an image without ever being shown to anybody, so the capture does not depend
 * on a window manager, a screen size, a mouse pointer, or which window happened to be in
 * front. The scene is built at a fixed size with fixed answers already typed in, rendered,
 * and written out.
 *
 * What it still depends on is the font. Text is rasterised by the machine doing the
 * rendering, so a different platform rewrites both files without a pixel of layout moving.
 * Same rule as the emulator pictures: check before believing the diff.
 *
 * The stage is shown, which is unavoidable -- an unshown scene has no layout and snapshots
 * as an empty rectangle -- but it is pushed off the edge of the display first, so running
 * this does not take over the screen you are working on.
 */
class SnapshotApp : Application() {

    override fun start(stage: Stage) {
        val out = File(System.getProperty("steady.snapshots.dir") ?: "docs/screenshots")
        out.mkdirs()

        // Answers that make the preview worth looking at: a real plan, fully filled in, so
        // the right-hand pane shows a block rather than an invitation to type.
        shoot(
            stage,
            out.resolve("10-creator-new.png"),
            NewPlanPane(
                stage,
                Creator.Draft(
                    goalDistance = "10k",
                    goalPace = "6:00",
                    checkUp = "35:00",
                    runsPerWeek = "3",
                    longRun = "45",
                    id = "sub60-10k",
                    name = "Ten kilometres under an hour",
                ),
            ).node,
        )

        val plan = when (val parsed = PlanJson.parse(File(SEED).readText())) {
            is Parsed.Ok -> parsed.value
            is Parsed.Failed -> error("$SEED: ${parsed.problems}")
        }
        val block = NextBlockPane(stage)
        val node = block.node
        block.load(plan, Creator.BlockDraft(checkUp = "33:00", runsPerWeek = "3"))
        shoot(stage, out.resolve("11-creator-block.png"), node)

        Platform.exit()
    }

    private fun shoot(stage: Stage, file: File, node: Pane) {
        stage.scene = Scene(node, WIDTH, HEIGHT)
        // Off the edge of the display: the stage has to be shown for the scene to lay out,
        // and it does not have to be shown to anybody.
        stage.x = -4000.0
        stage.y = -4000.0
        stage.show()
        // A layout pass has to have happened before the snapshot, or everything is at 0,0.
        node.applyCss()
        node.layout()
        val image = node.snapshot(null, null)
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file)
        println("    ${file.name}  ${image.width.toInt()}x${image.height.toInt()}")
        stage.hide()
    }

    private companion object {
        const val WIDTH = 1100.0
        const val HEIGHT = 760.0

        /** A published plan, so the block shown is one anybody can go and read. */
        const val SEED = "plans/sub6-10k.steadyplan"
    }
}

fun main() {
    println("==> drawing the creator")
    Application.launch(SnapshotApp::class.java)
}
