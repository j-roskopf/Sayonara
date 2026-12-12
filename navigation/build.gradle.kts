plugins {
    id("sayonara.compose.library")
    id("sayonara.metro")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":core:platform"))
                implementation(project(":domain"))
                implementation(project(":ui:core"))
                implementation(libs.jetbrains.navigation3.ui)
                implementation(libs.serialization.json)
            }
        }
        commonTest {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
