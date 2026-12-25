import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The screens and the game's logic, for the Android app (:app) and the PC app (:desktop).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.android.lint)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    android {
        namespace = "com.andreaserick.multiversechess.shared"
        compileSdk = 37
        minSdk = 24
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        androidResources {
            enable = true
        }
    }
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
            api(libs.compose.runtime)
            api(libs.compose.ui)
            api(libs.compose.foundation)
            api(libs.compose.material3)
            implementation(libs.compose.material.icons.core)
            api(libs.lifecycle.viewmodel)
            implementation(libs.okhttp)
        }
        androidMain.dependencies {
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.activity.compose)
            // Runs language models on the phone (arm64 and x86_64 only).
            implementation(libs.litertlm)
        }
        val desktopMain by getting {
            // The typefaces, which Android has as resources.
            resources.srcDir("src/commonFonts")
            dependencies {
                // Android has it built in.
                implementation(libs.org.json)
                implementation(libs.navigationevent.compose)
                // Windows' own encryption, for API keys, and its setting for animations.
                implementation(libs.jna.platform)
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlin.test.junit5)
                implementation(libs.junit.jupiter)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.okhttp.mockwebserver)
                runtimeOnly(libs.junit.platform.launcher)
            }
        }
    }
}

// The typefaces for Android, shared with the PC's.
androidComponents {
    onVariants { variant ->
        variant.sources.res?.addStaticSourceDirectory("src/commonFonts")
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
