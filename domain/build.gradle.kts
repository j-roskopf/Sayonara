plugins {
    id("sayonara.domain")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                api(project(":api"))
            }
        }
    }
}
