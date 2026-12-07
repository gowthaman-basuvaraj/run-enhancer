plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing material comes from the environment (injected by Jenkins) or from -P
// Gradle properties -- never from a file in the repo. Absent for local and debug builds, in
// which case the release APK is left unsigned and the CI release stage fails loudly.
fun secret(name: String): String? =
    System.getenv(name) ?: providers.gradleProperty(name).orNull

val releaseStoreFile: String? = secret("RELEASE_STORE_FILE")

/**
 * The version code is the number of commits: it only goes up, and it is the same number
 * whoever builds it.
 *
 * Play enforces this harder than anything else in a manifest -- an upload whose version code
 * is not strictly higher than the last is rejected, and a number once used can never be
 * reused. Unlike workout-app this does not stop the build when git is unreadable, because
 * there is no listing yet and a build from a tarball is a normal thing today. The day of the
 * first upload, copy workout-app's check across: by then "wrong and quiet" is the dangerous
 * failure, and a guessed version code is permanent.
 */
private fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", "-C", rootDir.absolutePath, *args) }
        .standardOutput.asText.get().trim().ifBlank { null }
}.getOrNull()

val gitVersionCode: Int = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1

val gitVersionName: String = run {
    val nearest = git("describe", "--tags", "--abbrev=0")
    when {
        nearest == null -> "0.1+" + gitVersionCode
        git("describe", "--tags", "--exact-match", "HEAD") != null -> nearest.removePrefix("v")
        else -> {
            val ahead = git("rev-list", "--count", nearest + "..HEAD")?.toIntOrNull() ?: 0
            nearest.removePrefix("v") + "+" + ahead
        }
    }
}

android {
    namespace = "com.gowthaman.steady"
    compileSdk = 36

    defaultConfig {
        applicationId = "life.steadyrun"
        // 28, to match workout-app: the two apps share a folder, so they should share a
        // floor as well.
        minSdk = 28
        targetSdk = 36
        versionCode = gitVersionCode
        versionName = gitVersionName
    }

    signingConfigs {
        create("release") {
            if (releaseStoreFile != null) {
                storeFile = file(releaseStoreFile)
                storePassword = secret("RELEASE_STORE_PASSWORD")
                keyAlias = secret("RELEASE_KEY_ALIAS")
                keyPassword = secret("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))

    // The screens live in :ui, so what is left here is the Android host: an activity, a
    // splash, the SAF document tree and a ViewModel to hang AppModel off. Compose itself
    // arrives through :ui.
    val composeBom = platform("androidx.compose:compose-bom:2026.02.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.documentfile:documentfile:1.1.0")

    implementation("androidx.compose.ui:ui")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

/** One command for a release, because a release is two artifacts. */
tasks.register("release") {
    group = "build"
    description = "Builds both release artifacts: the sideload APK and the Play bundle."
    dependsOn("assembleRelease", "bundleRelease")
}
