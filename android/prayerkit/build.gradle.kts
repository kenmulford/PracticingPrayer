import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Kotlin JVM only: with no Android or Compose dependency, importing either one fails to compile.
plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
}

// Prints every finding in the task's output, because a failed run otherwise shows only the first one.
lint {
    textReport = true
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    // `api`, because a record is built from a `SQLiteStatement`.
    api(libs.androidx.sqlite)
    // `api`, because `PrayerDatabase.read` hands its caller the driver's connection.
    api(libs.androidx.sqlite.bundled)
    // `api`, because `OnboardingCoordinator.state` is a `StateFlow`.
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The tests read the shared fixtures, so a changed fixture must run them again.
tasks.test {
    inputs.dir(rootDir.resolve("../contracts/backup")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("../contracts/db")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("../contracts/pin")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootDir.resolve("../contracts/share")).withPathSensitivity(PathSensitivity.RELATIVE)
}
