// Self-contained Android build pipeline for Steady.
//
// It provisions everything it needs by itself -- a Temurin JDK 17 and the Android SDK
// (command-line tools, platform-tools, platform android-36, build-tools 36.0.0) -- into a
// per-agent cache under $HOME/.android-ci, then builds with the committed Gradle wrapper
// (which downloads Gradle 8.14.4 itself). Nothing needs to be pre-installed on the agent
// except a POSIX shell with: git, curl, unzip, tar.
//
// The same shape as workout-tracking's pipeline, because the same agents run both and the
// tool cache is shared between them.
//
// Point a Jenkins "Pipeline from SCM" job at this repo; no global tool config required.

pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        timeout(time: 45, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '15', artifactNumToKeepStr: '10'))
    }

    parameters {
        booleanParam(
            name: 'RELEASE',
            defaultValue: false,
            description: 'Also build a signed release (production) APK. Requires the Jenkins ' +
                         'credentials listed in the "Build Signed Release" stage.'
        )
    }

    environment {
        // Persistent tool cache (survives workspace cleanups, so rebuilds are fast).
        TOOLS_DIR        = "${HOME}/.android-ci"
        JAVA_HOME        = "${HOME}/.android-ci/jdk-17"
        ANDROID_SDK_ROOT = "${HOME}/.android-ci/android-sdk"
        ANDROID_HOME     = "${HOME}/.android-ci/android-sdk"
        GRADLE_USER_HOME = "${HOME}/.android-ci/gradle"   // caches Gradle + dependencies
        // Pinned versions. cmdline-tools 23.0 -- 12.0 predates android-36 and cannot
        // install it.
        CMDLINE_TOOLS_VER = "16111833"
        ANDROID_API       = "36"
        BUILD_TOOLS_VER   = "36.0.0"
        PATH = "${HOME}/.android-ci/jdk-17/bin:${HOME}/.android-ci/android-sdk/platform-tools:${PATH}"
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                // checkout scm does not reliably bring tags, and the version name is read
                // from the nearest one.
                sh label: 'Fetch tags', script: '''
                    set -eu
                    git fetch --tags --force --quiet || true
                    echo "version name will be: $(
                        git describe --tags --abbrev=0 2>/dev/null || echo '(no tag)'
                    )"
                '''
            }
        }

        stage('Provision JDK 17') {
            steps {
                sh label: 'Install Temurin JDK 17', script: '''
                    set -eu
                    mkdir -p "$TOOLS_DIR"
                    if [ ! -x "$JAVA_HOME/bin/javac" ]; then
                        echo "==> Downloading Temurin JDK 17 (latest GA, linux x64)"
                        # For arm64 agents, change x64 -> aarch64 in the URL below.
                        curl -fSL "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse" \
                            -o /tmp/jdk17.tar.gz
                        rm -rf "$JAVA_HOME"; mkdir -p "$JAVA_HOME"
                        tar -xzf /tmp/jdk17.tar.gz -C "$JAVA_HOME" --strip-components=1
                        rm -f /tmp/jdk17.tar.gz
                    fi
                    "$JAVA_HOME/bin/java" -version
                '''
            }
        }

        stage('Provision Android SDK') {
            steps {
                sh label: 'Install Android SDK packages', script: '''
                    set -eu
                    SDKMANAGER="$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
                    if [ ! -x "$SDKMANAGER" ]; then
                        echo "==> Downloading Android command-line tools"
                        curl -fSL "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VER}_latest.zip" \
                            -o /tmp/cmdline-tools.zip
                        rm -rf "$ANDROID_SDK_ROOT/cmdline-tools/latest" "$ANDROID_SDK_ROOT/cmdline-tools/tmp"
                        mkdir -p "$ANDROID_SDK_ROOT/cmdline-tools/tmp"
                        unzip -q /tmp/cmdline-tools.zip -d "$ANDROID_SDK_ROOT/cmdline-tools/tmp"
                        # The zip extracts to a "cmdline-tools" dir; sdkmanager expects it at ".../latest".
                        mv "$ANDROID_SDK_ROOT/cmdline-tools/tmp/cmdline-tools" "$ANDROID_SDK_ROOT/cmdline-tools/latest"
                        rm -rf "$ANDROID_SDK_ROOT/cmdline-tools/tmp" /tmp/cmdline-tools.zip
                    fi

                    echo "==> Accepting licenses + installing SDK packages"
                    yes | "$SDKMANAGER" --sdk_root="$ANDROID_SDK_ROOT" --licenses >/dev/null 2>&1 || true
                    "$SDKMANAGER" --sdk_root="$ANDROID_SDK_ROOT" \
                        "platform-tools" "platforms;android-${ANDROID_API}" "build-tools;${BUILD_TOOLS_VER}"
                '''
            }
        }

        stage('Build & Test') {
            steps {
                sh label: 'Gradle unit tests + canaries + debug APK + CLI jar', script: '''
                    set -eu
                    echo "sdk.dir=$ANDROID_SDK_ROOT" > local.properties
                    chmod +x gradlew

                    # :core carries the engine the app and the CLI share, so its tests are the
                    # ones that matter most. It is Kotlin Multiplatform, so the task is
                    # :core:jvmTest -- there is no :core:test.
                    #
                    # compileKotlinLinuxX64 is the canary that keeps :core portable. The rule
                    # is that shared code may not touch java.*, and the JVM target cannot
                    # enforce it: java.* is on its classpath, so a stray import compiles
                    # happily and the rule survives only as long as everyone remembers it.
                    # Native has no JVM underneath, so the same import fails to compile, with
                    # a line number. The target name follows the build host, which this
                    # pipeline assumes is linux/x64. The first build on a fresh agent
                    # downloads the Kotlin/Native toolchain into $HOME/.konan; later ones
                    # reuse it.
                    #
                    # :ui gets the same guard through wasm rather than native -- Compose
                    # Multiplatform has no desktop-native target, and wasm has the useful
                    # property of refusing android.* as well as java.*. That second half
                    # matters more for screens than for logic: :ui:assembleDebug compiles a
                    # Context or a Toast in shared code without a word, because the Android
                    # target has them. This task is the only thing that does not.
                    #
                    # :creator:jar compiles the desktop plan creator. Built and not run: its
                    # window needs a display, and everything it decides is in :core, where
                    # CreatorTest covers it. Building it stops a rename in :core from going
                    # unnoticed until somebody opens the window.
                    ./gradlew --no-daemon --stacktrace clean \
                        :core:jvmTest :cli:test :app:testDebugUnitTest \
                        :core:compileKotlinLinuxX64 :ui:compileKotlinWasmJs \
                        assembleDebug :cli:jar :creator:jar
                '''
            }
        }

        stage('Check the published plans') {
            steps {
                sh label: 'Validate every plan with the jar that was just built', script: '''
                    set -eu
                    # The unit tests parse these files with the classes in the build
                    # directory. This runs the shipped jar against them instead, which is
                    # the thing a person actually downloads -- and it is the only step that
                    # would catch a packaging mistake such as a serializer R8 could not see.
                    for plan in plans/*.steadyplan; do
                        echo "== $plan"
                        "$JAVA_HOME/bin/java" -jar cli/build/libs/steady.jar validate "$plan"
                    done
                '''
            }
        }

        stage('Build Signed Release') {
            when { expression { params.RELEASE } }
            // The same four credentials the workout-tracking job uses, deliberately:
            //   android-release-keystore  -> Secret file   (the .jks/.keystore)
            //   android-keystore-password -> Secret text
            //   android-key-alias         -> Secret text
            //   android-key-password      -> Secret text
            //
            // One key for both apps. That is a normal way to run a small shop and it means
            // nothing to set up here, at the cost of the two apps sharing a fate: a
            // compromised key is a compromised key for both, and handing one app to someone
            // else later cannot be done by handing over the key. The app's signingConfig
            // reads these from the environment; see app/build.gradle.kts.
            steps {
                withCredentials([
                    file(credentialsId: 'android-release-keystore', variable: 'RELEASE_STORE_FILE'),
                    string(credentialsId: 'android-keystore-password', variable: 'RELEASE_STORE_PASSWORD'),
                    string(credentialsId: 'android-key-alias', variable: 'RELEASE_KEY_ALIAS'),
                    string(credentialsId: 'android-key-password', variable: 'RELEASE_KEY_PASSWORD'),
                ]) {
                    sh label: 'Gradle assembleRelease + bundleRelease (signed, R8-minified)', script: '''
                        set -eu
                        chmod +x gradlew
                        ./gradlew --no-daemon --stacktrace assembleRelease bundleRelease

                        # Fail loudly if an unsigned APK slipped through: without a keystore
                        # AGP emits app-release-unsigned.apk instead, which must never ship.
                        APK=app/build/outputs/apk/release/app-release.apk
                        test -f "$APK" || { echo "Signed release APK not found (unsigned build?)"; exit 1; }
                        "$ANDROID_SDK_ROOT/build-tools/${BUILD_TOOLS_VER}/apksigner" verify --verbose "$APK"

                        # The bundle needs checking a different way. An unsigned .aab keeps
                        # the same name -- there is no app-release-unsigned.aab -- so the
                        # filename proves nothing and only the signature does. apksigner
                        # cannot read a bundle; jarsigner can, because an .aab carries a JAR
                        # signature.
                        AAB=app/build/outputs/bundle/release/app-release.aab
                        test -f "$AAB" || { echo "Release bundle not found"; exit 1; }
                        # Not -strict: an upload key is self-signed by design, and -strict
                        # reports that as an error. "jar verified" vs "jar is unsigned" is the
                        # distinction that matters.
                        jarsigner -verify "$AAB" | tee /tmp/aab-verify.txt
                        grep -q "^jar verified" /tmp/aab-verify.txt || {
                            echo "Release bundle is NOT signed - Play would reject it"; exit 1; }
                    '''
                }
            }
        }
    }

    post {
        always {
            junit testResults: '**/build/test-results/**/*.xml',
                  allowEmptyResults: true
        }
        success {
            archiveArtifacts artifacts: 'app/build/outputs/apk/**/*.apk', fingerprint: true
            // Only produced by the release stage, so empty on an ordinary build.
            archiveArtifacts artifacts: 'app/build/outputs/bundle/release/*.aab',
                             allowEmptyArchive: true, fingerprint: true
            archiveArtifacts artifacts: 'cli/build/libs/steady.jar', fingerprint: true
            // The plans are what the app actually runs on. Archiving them means a build is
            // a complete, downloadable set: the app, the desktop logger, and the plans.
            archiveArtifacts artifacts: 'plans/*.plan.json, schema/plan.schema.json',
                             allowEmptyArchive: true, fingerprint: true
            // Release builds are minified, so keep the R8 mapping -- without it a production
            // stack trace is unreadable, and it is not reproducible from a later build.
            archiveArtifacts artifacts: 'app/build/outputs/mapping/release/mapping.txt',
                             allowEmptyArchive: true, fingerprint: true
            sh 'echo "Artifacts:"; find app/build/outputs -name "*.apk" -o -name "*.aab" | xargs -r ls -lh'
        }
    }
}
