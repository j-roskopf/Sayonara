plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":backend:jobs"))
    implementation(project(":backend:publish"))
    implementation(project(":core:layout"))
    implementation(project(":api"))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    testImplementation(libs.ktor.client.mock)
    testImplementation(project(":backend:testing"))
}
