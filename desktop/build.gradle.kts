import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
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

// What goes next to the program: the licences of everything in it.
val licenses = tasks.register<Sync>("licenses") {
    from("licenses")
    from(rootProject.file("app/src/main/assets/licenses")) { include("*-OFL.txt") }
    from(rootProject.file("LICENSE")) { rename { "LICENSE.txt" } }
    into(layout.buildDirectory.dir("installed/common/licenses"))
}

// The plugin itself wouldn't package again when only these change.
tasks.withType<AbstractJPackageTask>().configureEach { inputs.files(licenses) }

compose.desktop {
    application {
        providers.gradleProperty("desktop.jdk").orNull?.takeIf { it.isNotBlank() }?.let { javaHome = it }
        mainClass = "com.andreaserick.multiversechess.desktop.MainKt"
        // The relay for online games, as for Android: relay.url in gradle.properties. To use one on this
        // computer: ./gradlew :desktop:run -Prelay.url=http://localhost:8787
        jvmArgs("-Drelay.url=" + providers.gradleProperty("relay.url").getOrElse("").trimEnd('/'))
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Madness Chess"
            packageVersion = providers.gradleProperty("app.version").get()
            description = "Chess with time travel and parallel timelines"
            vendor = "Andreas Erick"
            copyright = "© 2026 Andreas Erick"
            // Besides what the plugin finds by itself: encryption for HTTPS, and screen readers.
            modules("java.instrument", "jdk.unsupported", "jdk.crypto.ec", "jdk.accessibility")
            appResourcesRootDir.set(layout.dir(licenses.map { it.destinationDir.parentFile.parentFile }))
            windows {
                iconFile.set(project.file("icon.ico"))
                // Without asking for an administrator.
                perUserInstall = true
                menu = true
                // Without one, its folder in the Start menu is called "Unknown".
                menuGroup = "Madness Chess"
                shortcut = true
                // How Windows knows a new version of the same program; never to be changed.
                upgradeUuid = "6bfb6cd4-9a3a-491d-86f1-6050be446243"
            }
        }
    }
}

tasks.test {
    useJUnitPlatform()
}
