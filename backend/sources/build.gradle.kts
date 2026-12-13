plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":backend:ytdlp"))
    implementation(project(":api"))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.client.mock)
    testImplementation(project(":backend:testing"))
}
