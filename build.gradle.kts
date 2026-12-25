plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.multiplatform.library) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

// What CI runs (.github/workflows/ci.yml): `./gradlew verify`. The relay's tests are separate:
// `npm --prefix relay test`.
tasks.register("verify") {
    group = "verification"
    description = "Runs the engine's, the benchmark's, the shared code's and the PC app's tests and Android's lint for the shared code and the app, and builds a debug APK and the PC app."
    dependsOn(":engine:test", ":bench:test", ":shared:desktopTest", ":desktop:test", ":desktop:jar", ":shared:lintAndroidMain", ":app:lintDebug", ":app:assembleDebug")
}
