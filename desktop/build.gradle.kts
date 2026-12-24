import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The PC app: a window around the shared screens (:shared).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jna.platform)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

compose.desktop {
    application {
        mainClass = "com.andreaserick.multiversechess.desktop.MainKt"
        // The relay for online games, as for Android: relay.url in gradle.properties. To use one on this
        // computer: ./gradlew :desktop:run -Prelay.url=http://localhost:8787
        jvmArgs("-Drelay.url=" + providers.gradleProperty("relay.url").getOrElse("").trimEnd('/'))
    }
}

tasks.test {
    useJUnitPlatform()
}
