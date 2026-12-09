pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    // PREFER_SETTINGS rather than FAIL_ON_PROJECT_REPOS: :ui declares a wasm target as its
    // portability canary, and the Kotlin plugin adds its own nodejs.org repository to fetch
    // the Node distribution that target's tooling wants. Under FAIL_ON_PROJECT_REPOS the
    // build dies at configuration time with a message about "unknown code" adding a
    // repository, which tells nobody anything. Declaring that repository here instead keeps
    // every dependency this project resolves visible in one file.
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        ivy("https://nodejs.org/dist") {
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
    }
}

rootProject.name = "Steady"
include(":core")
include(":ui")
include(":app")
include(":cli")
include(":creator")
