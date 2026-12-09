// Versions are pinned as a set; bump them together, not individually.
//
// The pins come from workout-app, where the reasons were paid for once already:
//
// AGP 8.13.2 / compileSdk 36: androidx releases newer than the ones in app/build.gradle.kts
// require AGP 9 and compileSdk 37. Moving up means installing SDK platform 37 first.
//
// Kotlin 2.2.20: the R8 inside AGP 8.13.2 cannot parse the class metadata Kotlin 2.3+ emits.
// It still builds, but R8 silently skips its Kotlin-aware optimisations. Kotlin moves when
// AGP does. The serialization plugin version must equal the Kotlin version exactly.
//
// Compose Multiplatform 1.10.3: the line that targets Kotlin 2.2, which is where AGP pins
// us. 1.12 needs compileSdk 37 and AGP 9.1.
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.2.20" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.20" apply false
    id("org.jetbrains.compose") version "1.10.3" apply false
    id("org.openjfx.javafxplugin") version "0.1.0" apply false
}
