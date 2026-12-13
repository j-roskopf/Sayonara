plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":api"))
    implementation(libs.ktor.client.core)
    testImplementation(project(":backend:testing"))
}
