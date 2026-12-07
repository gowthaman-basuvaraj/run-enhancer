// The screens, built once for every platform that will show them.
//
// Compose Multiplatform rather than Android Compose, for one reason: when an iOS app
// happens it should be a host and a handful of actuals, not a second set of screens.
// Nothing in commonMain may import android.*, androidx.* or java.* -- the wasm target below
// is what enforces it.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvmToolchain(17)
    androidTarget()

    // The canary, and the reason this module can be trusted. Shared UI must not reach for a
    // Context, a Toast or java.time, and the Android target compiles all three without
    // complaint -- it has them. wasm has neither runtime underneath it, so it fails the
    // build instead, with a line number. It is never shipped; it exists to be compiled.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs()

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))

            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            // Only the core icon set: every icon these screens use is in it. The extended
            // set is the same icons plus about two thousand more, and costs 15 MB of dex
            // that R8 removes from release builds but not from debug ones.
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
        }

        androidMain.dependencies {
            // Platform seams only: the folder picker, the plan-file picker and the back
            // button need an Activity, and the run screen needs the vibrator.
            implementation("androidx.activity:activity-compose:1.11.0")
            implementation("androidx.core:core-ktx:1.17.0")
        }
    }
}

android {
    namespace = "com.gowthaman.steady.sharedui"
    compileSdk = 36
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
