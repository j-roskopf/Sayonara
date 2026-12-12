plugins {
    id("sayonara.kmp.library")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(libs.serialization.json)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.coroutines.test)
            }
        }
    }
}
