plugins {
    id("sayonara.kmp.library")
    id("sayonara.metro")
}

kotlin {
    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":core:platform"))
                implementation(project(":domain"))
                implementation(project(":data:network"))
                implementation(project(":data:server"))
                implementation(project(":data:settings"))
                implementation(project(":data:updates"))
                implementation(project(":navigation"))
                implementation(project(":feature:connect"))
                implementation(project(":feature:newjob"))
                implementation(project(":feature:jobs"))
                implementation(project(":feature:library"))
                implementation(project(":feature:settings"))
                implementation(libs.ktor.client.core)
                implementation(libs.lifecycle.viewmodel)
            }
        }
    }
}
