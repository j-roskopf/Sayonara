plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":api"))
    implementation(libs.jaudiotagger)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    testImplementation(libs.ktor.client.mock)
    testImplementation(project(":backend:testing"))
}
