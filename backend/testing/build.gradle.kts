plugins {
    id("sayonara.backend.library")
}

dependencies {
    api(project(":api"))
    api(project(":backend:core"))
    api(libs.ktor.client.core)
    api(libs.ktor.server.core)
    api(libs.ktor.server.netty)
    api(libs.ktor.server.content.negotiation)
    api(libs.ktor.serialization.json)
    testImplementation(libs.ktor.server.test.host)
}
