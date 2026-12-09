// The plan creator: a window, run from this machine.
//
// Deliberately not on the phone. Writing a plan is six decisions about the next six months,
// taken sitting down with the method open beside you; the phone is where a plan is executed,
// which is a different job on a different day. docs/app-design.md section 7 has the argument.
//
// Thin on purpose. Everything that decides anything is in :core -- Creator asks the
// questions and PlanBuilder writes the plan -- so this module is a form, a preview pane and
// a file dialog. The web version that may come later replaces exactly this much.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.openjfx.javafxplugin")
    application
}

kotlin {
    jvmToolchain(17)
}

javafx {
    version = "21.0.5"
    // Controls brings base and graphics with it. No FXML: the whole window is forty lines of
    // Kotlin, and a second file in a second language to describe it would be the larger half.
    // swing is here only for SwingFXUtils, which turns a JavaFX image into
    // something ImageIO can write. It is the reference screenshots and nothing else.
    modules = listOf("javafx.controls", "javafx.swing")
}

application {
    mainClass.set("com.gowthaman.steady.creator.MainKt")
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
}

// Redraws creator/ screenshots in docs/screenshots. The window draws itself into a file, so
// this needs no emulator and no window manager; see Snapshots.kt.
tasks.register<JavaExec>("snapshots") {
    group = "documentation"
    description = "Redraw the plan creator's reference screenshots"
    mainClass.set("com.gowthaman.steady.creator.SnapshotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootProject.projectDir
    // The javafx plugin adds its module arguments to tasks it knows about; this one it does
    // not, so the modules go on the classpath the same way `run` gets them.
    jvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
