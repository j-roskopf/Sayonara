plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":backend:ytdlp"))
    implementation(project(":backend:sources"))
    implementation(project(":backend:matching"))
    implementation(project(":backend:tagging"))
    implementation(project(":backend:publish"))
    implementation(project(":core:layout"))
    implementation(project(":api"))
    testImplementation(project(":backend:testing"))
}
