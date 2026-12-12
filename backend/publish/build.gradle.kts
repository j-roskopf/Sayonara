plugins {
    id("sayonara.backend.library")
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":core:layout"))
    implementation(project(":api"))
}
