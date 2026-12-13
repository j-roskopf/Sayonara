plugins {
    id("sayonara.ui")
}

extensions.extraProperties.set("sayonaraIosTargets", false)

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":api"))
                implementation(project(":core:layout"))
                implementation(project(":domain"))
                implementation(project(":ui:core"))
            }
        }
    }
}
