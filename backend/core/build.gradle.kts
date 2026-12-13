plugins {
    id("sayonara.backend.library")
    alias(libs.plugins.sqldelight)
}

sqldelight {
    databases {
        create("SayonaraServerDatabase") {
            packageName.set("com.sayonara.app.db")
            dialect("app.cash.sqldelight:sqlite-3-38-dialect:${libs.versions.sqldelight.get()}")
        }
    }
}

dependencies {
    api(project(":api"))
    api(project(":core:layout"))
    implementation(libs.sqldelight.runtime)
    implementation(libs.sqldelight.coroutines.extensions)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.server.call.logging)
    testImplementation(libs.ktor.server.auth)
}
