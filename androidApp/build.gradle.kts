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

val androidKeystorePath = providers.gradleProperty("sayonara.android.keystorePath")
    .orElse(providers.environmentVariable("ANDROID_KEYSTORE_PATH"))
    .map(String::trim)
    .filter(String::isNotEmpty)
val androidKeystorePassword = providers.gradleProperty("sayonara.android.keystorePassword")
    .orElse(providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD"))
    .filter(String::isNotEmpty)
val androidKeyAlias = providers.gradleProperty("sayonara.android.keyAlias")
    .orElse(providers.environmentVariable("ANDROID_KEY_ALIAS"))
    .map(String::trim)
    .filter(String::isNotEmpty)
val androidKeyPassword = providers.gradleProperty("sayonara.android.keyPassword")
    .orElse(providers.environmentVariable("ANDROID_KEY_PASSWORD"))
    .filter(String::isNotEmpty)

val hasReleaseSigning = androidKeystorePath.isPresent &&
    androidKeystorePassword.isPresent &&
    androidKeyAlias.isPresent &&
    androidKeyPassword.isPresent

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

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(androidKeystorePath.get())
                storePassword = androidKeystorePassword.get()
                keyAlias = androidKeyAlias.get()
                keyPassword = androidKeyPassword.get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":core:platform"))
    implementation(libs.androidx.activity.compose)
}
