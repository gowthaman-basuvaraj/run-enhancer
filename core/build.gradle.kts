// Shared Kotlin: the plan model, the plan parser, the pace card, the fold that works out
// where you are, the gate, and the CSV format.
//
// Multiplatform rather than plain JVM so the same engine can back an iOS app later without
// a second implementation of anything. Nothing in commonMain may import android.*,
// androidx.* or java.* -- the first two would break the CLI, and the third would break iOS.
// That rule is the whole reason this module exists, and only the native and wasm targets
// below actually enforce it.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    jvmToolchain(17)

    jvm {
        // The CLI consumes this target, and :app will too.
        testRuns["test"].executionTask.configure { useJUnit() }
    }

    // iOS is only declared on a Mac, because Kotlin/Native cannot build Apple targets on
    // any other host. Declaring them unconditionally would break every Windows and Linux
    // build for the sake of a target they cannot compile anyway.
    //
    // wasm has neither a JVM nor an Android runtime underneath it, so it catches a stray
    // java.* import the way the native target below does -- and unlike that target it is
    // host-independent. It exists here mainly so :ui can have the same guard: :ui's wasm
    // canary cannot compile unless the module it depends on also builds for wasm.
    //
    // Declaring it makes Gradle resolve a Node distribution from nodejs.org, which is why
    // settings.gradle declares that repository explicitly. Nothing here ever runs on Node.
    // No browser() or nodejs(): those add test tasks that want a Node distribution, Yarn
    // and a headless browser, none of which exist here and none of which would run a
    // single test. The main compilation is the whole of the guard.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs()

    val os = System.getProperty("os.name")
    when {
        os.startsWith("Mac") -> {
            iosArm64()
            iosSimulatorArm64()
        }
        // A native canary on every other host. The JVM target cannot catch a java.* import
        // in commonMain -- java.* is right there on the JVM -- so without a non-JVM target
        // the "no java.* in common" rule is a comment nobody enforces.
        os.startsWith("Windows") -> mingwX64()
        else -> linuxX64()
    }

    sourceSets {
        commonMain.dependencies {
            // api, not implementation: LocalDate is all over this module's public
            // signatures, so consumers need it on their own classpath too.
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")

            // api for the same reason -- Plan and friends are @Serializable, and the CLI
            // and the app both re-serialize them.
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

            // AppModel exposes StateFlow, so this is api too: the screens collect it
            // directly. The version matches what the Android app resolves to, so :core
            // does not drag a second copy of coroutines onto its classpath.
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        }
        jvmTest.dependencies {
            implementation("junit:junit:4.13.2")
        }
    }
}
