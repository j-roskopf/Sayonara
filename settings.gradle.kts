pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
        maven("https://cache-redirector.jetbrains.com/intellij-dependencies")
    }
}

rootProject.name = "Sayonara"
includeBackendModules()
include(":androidApp")
include(":composeApp")
include(":api")
include(":domain")
include(":navigation")
include(":core:di")
include(":core:layout")
include(":core:platform")
include(":data:network")
include(":data:server")
include(":data:settings")
include(":data:updates")
include(":ui:core")
include(":ui:preview")
include(":feature:connect")
include(":feature:newjob")
include(":feature:jobs")
include(":feature:library")
include(":feature:settings")

fun includeBackendModules() {
    rootDir.resolve("backend")
        .listFiles()
        .orEmpty()
        .filter { moduleDir -> moduleDir.isDirectory && moduleDir.resolve("build.gradle.kts").isFile }
        .sortedBy { moduleDir -> moduleDir.name }
        .forEach { moduleDir -> include(":backend:${moduleDir.name}") }
}
