plugins {
    id("sayonara.data")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":core:platform"))
                implementation(project(":data:network"))
            }
        }
    }
}
