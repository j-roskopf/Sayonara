plugins {
    id("sayonara.data")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":api"))
                implementation(project(":core:platform"))
                implementation(project(":domain"))
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.ktor.client.mock)
            }
        }
    }
}
