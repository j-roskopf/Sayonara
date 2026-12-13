import sayonara.libs

plugins {
    id("sayonara.compose.library")
}

kotlin {
    sourceSets {
        named("commonMain") {
            dependencies {
                implementation(project(":domain"))
                implementation(libs.findLibrary("coroutines-core").get())
            }
        }
    }
}
