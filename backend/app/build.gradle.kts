plugins {
    id("sayonara.backend")
}

application {
    mainClass.set("com.sayonara.app.backend.MainKt")
    applicationName = "sayonara-server"
}

dependencies {
    implementation(project(":backend:core"))
    implementation(project(":backend:ytdlp"))
    implementation(project(":backend:sources"))
    implementation(project(":backend:matching"))
    implementation(project(":backend:tagging"))
    implementation(project(":backend:publish"))
    implementation(project(":backend:jobs"))
    implementation(project(":backend:plex"))
    implementation(libs.ktor.server.sse)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.partial.content)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)

    testImplementation(project(":backend:testing"))
    testImplementation(project(":api"))
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.jaudiotagger)
    testImplementation(libs.ktor.server.sse)
}


val serverJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(org.gradle.jvm.toolchain.JavaLanguageVersion.of(22))
}

tasks.withType<org.gradle.api.tasks.JavaExec>().configureEach {
    javaLauncher.set(serverJavaLauncher)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    javaLauncher.set(serverJavaLauncher)
}
