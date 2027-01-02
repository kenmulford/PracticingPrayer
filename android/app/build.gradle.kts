plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** The trimmed output of a git command, or null when git is missing or fails. */
fun git(vararg args: String): String? = runCatching {
    val run = providers.exec {
        workingDir = rootDir
        commandLine("git", *args)
        isIgnoreExitValue = true
    }
    run.standardOutput.asText.get().trim().takeIf { run.result.get().exitValue == 0 }
}.getOrNull()

// A shallow clone counts only the commits it fetched, which would give a version code Play
// refuses, so there is no fallback and no override.
fun commitCount(): Int =
    git("rev-parse", "--is-shallow-repository")
        ?.takeIf { it == "false" }
        ?.let { git("rev-list", "--count", "HEAD")?.toIntOrNull() }
        ?: throw GradleException(
            "Cannot compute the version code: this is a shallow clone, or git failed. " +
                "Run 'git fetch --unshallow' in a full clone of the repository."
        )

// The upload key comes from the environment, so no password is on a command line or in the repository.
val uploadKey = listOf("ANDROID_KEYSTORE_PATH", "ANDROID_SIGNING_STORE_PASS", "ANDROID_SIGNING_KEY_PASS")
    .associateWith { providers.environmentVariable(it).orNull.orEmpty() }
val unsetKeyVariables = uploadKey.filterValues { it.isEmpty() }.keys

// A partly set key is a mistake, which would otherwise build an unsigned bundle without a word.
if (unsetKeyVariables.isNotEmpty() && unsetKeyVariables.size < uploadKey.size) {
    throw GradleException(
        "Cannot sign the release build: set ${unsetKeyVariables.joinToString()} too, " +
            "or unset all of ${uploadKey.keys.joinToString()}."
    )
}

android {
    namespace = "com.multithreadedllc.prayercards"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.multithreadedllc.prayercards"
        minSdk = 24
        targetSdk = 36
        // The offset keeps the code above every MAUI build's, which was the bare commit count.
        versionCode = 2_000_000 + commitCount()
        versionName = "2.0.0"
        testInstrumentationRunner = "com.multithreadedllc.prayercards.PrayerTestRunner"
        // A test stuck in a wait with no limit of its own fails with its stack instead of holding the run.
        testInstrumentationRunnerArguments["timeout_msec"] = "300000"
        // The store capture needs the window and the status bar that `scripts/store-screenshots.sh` sets.
        testInstrumentationRunnerArguments["notAnnotation"] = "com.multithreadedllc.prayercards.StoreCapture"
    }

    // With none of the three set, the release build stays unsigned, as CI and a local check build it.
    signingConfigs {
        if (unsetKeyVariables.isEmpty()) {
            create("upload") {
                storeFile = file(uploadKey.getValue("ANDROID_KEYSTORE_PATH"))
                storePassword = uploadKey.getValue("ANDROID_SIGNING_STORE_PASS")
                keyAlias = "prayerapp"
                keyPassword = uploadKey.getValue("ANDROID_SIGNING_KEY_PASS")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload")
            // R8 in full mode, with resource shrinking and the keep rules of src/release/keepRules.
            optimization {
                enable = true
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    sourceSets {
        // What 1.7.2 leaves behind, the database the launch rebuild is tested against and the backups a
        // restore is tested with.
        getByName("androidTest") {
            assets.directories.add("../../contracts/android-upgrade")
            assets.directories.add("../../contracts/backup")
            assets.directories.add("../../contracts/db")
        }
    }

    // Prints every finding in the task's output, because a failed run otherwise shows only the first one.
    lint {
        textReport = true
    }
}

// StringResourcesTest, LintGateTest and ReleaseShrinkingTest read these files from the source tree, tests read
// the shared databases, and those of Confirm Import read a shared link. Without the inputs, Gradle reuses the
// last result after a change to one of them alone.
tasks.withType<Test>().configureEach {
    inputs.file("src/main/res/values/strings.xml").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("../scripts/unit-tests.sh").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("src/release/keepRules/rules.keep").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("../gradle.properties").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("build.gradle.kts").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("../prayerkit/build.gradle.kts").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("../../contracts/db").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("../../contracts/share").withPathSensitivity(PathSensitivity.RELATIVE)
}

// The Android build of the SQLite driver loads a library that only a device has, and its classes would
// hide those of the desktop build on the JVM.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "androidx.sqlite", module = "sqlite-bundled-android")
}

dependencies {
    implementation(project(":prayerkit"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.material3.adaptive)
    implementation(libs.androidx.material3.adaptive.navigation3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)
    constraints {
        implementation(libs.androidx.fragment) {
            because("Activity 1.2.0 and later need Fragment 1.3.0 or later")
        }
    }
    implementation(libs.androidx.window)
    implementation(libs.androidx.window.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.compose.ui.tooling.preview)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // The driver's desktop build, which the tests open a database with.
    testImplementation(libs.androidx.sqlite.bundled.jvm)

    // What `android preview render` draws the previews with.
    debugImplementation(libs.androidx.compose.ui.tooling)
    // The empty activity that `createComposeRule` launches.
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4.accessibility)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
