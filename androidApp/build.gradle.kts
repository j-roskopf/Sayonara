val sayonaraVersionName = providers.gradleProperty("sayonara.versionName")
    .orElse(providers.environmentVariable("SAYONARA_VERSION_NAME"))
    .orElse("1.0.0")

val sayonaraVersionCode = providers.gradleProperty("sayonara.versionCode")
    .orElse(providers.environmentVariable("SAYONARA_VERSION_CODE"))
    .map(String::toInt)
    .orElse(1)

plugins {
    alias(libs.plugins.androidApplication)
}

android {
    namespace = "com.sayonara.app.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.sayonara.app"
        minSdk = 26
        targetSdk = 36
        versionCode = sayonaraVersionCode.get()
        versionName = sayonaraVersionName.get()
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":core:platform"))
    implementation(libs.androidx.activity.compose)
}
