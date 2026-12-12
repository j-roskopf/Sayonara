plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":backend:ytdlp"))
    implementation(project(":api"))
    implementation(project(":core:layout"))
    testImplementation(project(":backend:testing"))
}
