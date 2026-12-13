plugins {
    id("sayonara.data")
}

kotlin {
    sourceSets {
        commonTest {
            dependencies {
                implementation(libs.ktor.client.mock)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
            }
        }
        commonMain {
            dependencies {
                implementation(project(":data:network"))
                implementation(project(":data:settings"))
                implementation(project(":core:platform"))
                implementation(project(":api"))
                implementation(libs.ktor.client.core)
            }
        }
        commonTest {
            dependencies {
                implementation(libs.ktor.client.mock)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
            }
        }
    }
}
