plugins {
    id("sayonara.kmp.library")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":api"))
            }
        }
        commonTest {
            dependencies {
                implementation(libs.coroutines.test)
            }
        }
        desktopTest {
            dependencies {
                implementation(libs.serialization.json)
            }
        }
    }
}
