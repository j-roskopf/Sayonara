plugins {
    id("sayonara.feature")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":api"))
                implementation(project(":core:layout"))
                implementation(project(":core:platform"))
                implementation(project(":data:server"))
                implementation(project(":data:settings"))
                implementation(project(":data:updates"))
            }
        }
        commonTest {
            dependencies {
                implementation(libs.ktor.client.mock)
            }
        }
    }
}
