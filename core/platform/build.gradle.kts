plugins {
    id("sayonara.compose.library")
    alias(libs.plugins.kotlinSerialization)
}

val sayonaraVersionName = providers.environmentVariable("SAYONARA_VERSION_NAME")
    .orElse(providers.gradleProperty("sayonara.versionName"))
    .orElse("1.0.0")

val sayonaraVersionCode = providers.environmentVariable("SAYONARA_VERSION_CODE")
    .orElse(providers.gradleProperty("sayonara.versionCode"))
    .map(String::toInt)
    .orElse(1)

val sayonaraBuildInfoOutput = layout.buildDirectory.dir("generated/sayonaraBuildInfo/kotlin")
val generateSayonaraBuildInfo = tasks.register("generateSayonaraBuildInfo") {
    val outputDir = sayonaraBuildInfoOutput
    inputs.property("versionName", sayonaraVersionName)
    inputs.property("versionCode", sayonaraVersionCode)
    inputs.property("githubOwner", "j-roskopf")
    inputs.property("githubRepo", "Sayonara")
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("com/sayonara/app/platform/SayonaraBuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.sayonara.app.platform

            object SayonaraBuildInfo {
                const val versionName: String = "${sayonaraVersionName.get()}"
                const val versionCode: Int = ${sayonaraVersionCode.get()}
                const val githubOwner: String = "j-roskopf"
                const val githubRepo: String = "Sayonara"
            }
            """.trimIndent() + "\n",
        )
    }
}

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(sayonaraBuildInfoOutput)
            dependencies {
                implementation(project(":domain"))
                implementation(libs.coroutines.core)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
                implementation(libs.serialization.json)
            }
        }
        androidMain {
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.fragment)
                implementation(libs.ktor.client.okhttp)
            }
        }
        desktopMain {
            dependencies {
                implementation(libs.ktor.client.cio)
            }
        }
        wasmJsMain {
            dependencies {
                implementation(libs.ktor.client.js)
            }
        }
        iosMain {
            dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }
    }
}

tasks.configureEach {
    val compileUsesCommonMainSources =
        name.startsWith("compile") &&
            (name.contains("Kotlin") || name.startsWith("compileAndroid"))
    if (compileUsesCommonMainSources) {
        dependsOn(generateSayonaraBuildInfo)
    }
}
