// The desktop side of Steady. Produces a self-contained jar so it runs on any machine with
// a JDK and nothing else installed:  java -jar steady.jar next
//
// Depends on :core and never on :ui. Everything it prints is computed by the same functions
// the phone will use, which is the point of having a :core at all.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.gowthaman.steady.cli.MainKt")
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
}

tasks.jar {
    archiveBaseName.set("steady")
    archiveVersion.set("")
    manifest { attributes["Main-Class"] = "com.gowthaman.steady.cli.MainKt" }
    // Fold the Kotlin stdlib and :core in, so there is no classpath to assemble by hand.
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/LICENSE*")
}
