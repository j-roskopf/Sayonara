import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Environment wins so CI can inject the release version; gradle.properties is the local default.
val sayonaraVersionName = providers.environmentVariable("SAYONARA_VERSION_NAME")
    .orElse(providers.gradleProperty("sayonara.versionName"))
    .orElse("1.0.0")

val sayonaraVersionCode = providers.environmentVariable("SAYONARA_VERSION_CODE")
    .orElse(providers.gradleProperty("sayonara.versionCode"))
    .map(String::toInt)
    .orElse(1)

// Installer bundle version. Windows MSI caps the fields at MAJOR/MINOR <= 255 and
// BUILD <= 65535, so this stays coarse (hour granularity); the tag carries the minute.
val sayonaraPackageVersion = providers.environmentVariable("SAYONARA_PACKAGE_VERSION")
    .orElse(providers.gradleProperty("sayonara.packageVersion"))
    .orElse("1.0.1")

val desktopJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(22))
}
val desktopJavaHome = desktopJavaLauncher.map { launcher ->
    launcher.metadata.installationPath.asFile.absolutePath
}

val sayonaraDesktopProguard = providers.gradleProperty("sayonara.desktopProguard")
    .orElse(providers.environmentVariable("SAYONARA_DESKTOP_PROGUARD"))
    .map(String::toBoolean)
    .orElse(false)

val macosSigningIdentity = providers.gradleProperty("sayonara.macos.signingIdentity")
    .orElse(providers.environmentVariable("MACOS_SIGNING_IDENTITY"))
    .map { it.removePrefix("Developer ID Application: ").trim() }
    .filter { it.isNotEmpty() }

val macosKeychain = providers.gradleProperty("sayonara.macos.keychain")
    .orElse(providers.environmentVariable("MACOS_KEYCHAIN"))
    .filter { it.isNotEmpty() }

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.roborazzi)
}

kotlin {
    jvmToolchain(22)
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    android {
        namespace = "com.sayonara.app"
        compileSdk = 37
        minSdk = 26
        androidResources {
            enable = true
        }
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        withHostTest {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_22)
        }
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "sayonara.js"
            }
        }
        binaries.executable()
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            binaryOption("bundleId", "com.sayonara.app.ComposeApp")
            isStatic = true
        }
    }

    sourceSets {
        val commonMain by getting
        val commonTest by getting
        val desktopMain by getting
        val desktopTest by getting
        val wasmJsMain by getting
        val androidHostTest by getting {
            kotlin.srcDir("src/androidUnitTest/kotlin")
        }
        commonMain.dependencies {
            implementation(project(":api"))
            implementation(project(":core:layout"))
            implementation(project(":core:platform"))
            implementation(project(":core:di"))
            implementation(project(":data:network"))
            implementation(project(":data:server"))
            implementation(project(":data:settings"))
            implementation(project(":data:updates"))
            implementation(project(":domain"))
            implementation(project(":feature:connect"))
            implementation(project(":feature:newjob"))
            implementation(project(":feature:jobs"))
            implementation(project(":feature:library"))
            implementation(project(":feature:settings"))
            implementation(project(":navigation"))
            implementation(project(":ui:core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.components.resources)
            implementation(libs.jetbrains.navigation3.ui)
            implementation(libs.coroutines.core)
            implementation(libs.lifecycle.viewmodel)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.json)
            implementation(libs.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
            implementation(libs.coroutines.test)
        }
        desktopTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.junit)
            implementation(libs.coroutines.test)
            implementation(libs.compose.ui.test.junit4)
            implementation(libs.roborazzi.compose.desktop)
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.cio)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.json)
            implementation(project(":ui:preview"))
        }
        androidHostTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.junit)
            implementation(libs.androidx.test.core)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.rules)
            implementation(libs.androidx.test.ext.junit)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
            implementation(libs.androidx.activity.compose)
            implementation("androidx.compose.ui:ui-test-junit4")
            implementation("androidx.compose.ui:ui-test-manifest")
            implementation(libs.robolectric)
            implementation(libs.roborazzi.compose)
            implementation(libs.roborazzi.core)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.runtime)
            implementation(project(":ui:preview"))
        }
        wasmJsTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.fragment)
            implementation(libs.ktor.client.okhttp)
        }
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
            implementation(libs.ktor.client.cio)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
            implementation(libs.kotlinx.browser)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
}

roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/screenshotTest/roborazzi"))
}

compose.desktop {
    application {
        mainClass = "com.sayonara.app.MainKt"
        javaHome = desktopJavaHome.get()
        jvmArgs += listOf("-Xms64m", "-Xmx768m")
        buildTypes.release.proguard {
            isEnabled.set(sayonaraDesktopProguard)
        }
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            modules(
                "java.desktop",
                "java.instrument",
                "java.logging",
                "java.management",
                "java.net.http",
                "java.sql",
                "java.xml",
                "jdk.httpserver",
                "jdk.unsupported",
            )
            packageName = "Sayonara"
            packageVersion = sayonaraPackageVersion.get()
            macOS {
                bundleID = "com.sayonara.app"
                iconFile.set(project.file("src/desktopMain/resources/icons/sayonara.icns"))
                if (macosSigningIdentity.isPresent) {
                    signing {
                        sign.set(true)
                        identity.set(macosSigningIdentity.get())
                        if (macosKeychain.isPresent) {
                            keychain.set(macosKeychain.get())
                        }
                    }
                }
            }
            windows {
                iconFile.set(project.file("src/desktopMain/resources/icons/sayonara.ico"))
                msiPackageVersion = sayonaraPackageVersion.get()
                upgradeUuid = "7C4A9D4F-77E5-4C4A-9C43-0F5E7BD0C7A1"
            }
            linux {
                iconFile.set(project.file("src/desktopMain/resources/icons/sayonara.png"))
            }
        }
    }
}


tasks.withType<JavaExec>().configureEach {
    javaLauncher.set(desktopJavaLauncher)
    systemProperty("sayonara.debug", "true")
}

tasks.withType<Test>().configureEach {
    javaLauncher.set(desktopJavaLauncher)
    systemProperty("sayonara.debug", "true")
}
