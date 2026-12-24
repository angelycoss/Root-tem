import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ver = Properties().apply { file("../version.properties").inputStream().use { load(it) } }

android {
    namespace = "com.claude.roottem"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.claude.roottem"
        minSdk = 26
        targetSdk = 34
        versionCode = ver.getProperty("versionCode").trim().toInt()
        versionName = ver.getProperty("versionName").trim()
    }

    // Clave PUBLICA a proposito: el keystore y su contraseña están en el repositorio
    // (keystore/roottem-public.jks, contraseña "roottem-public", alias "roottem-public").
    // Así todas las versiones llevan siempre la misma firma y se actualizan sin desinstalar.
    signingConfigs {
        create("release") {
            storeFile = rootProject.file("keystore/roottem-public.jks")
            storePassword = "roottem-public"
            keyAlias = "roottem-public"
            keyPassword = "roottem-public"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}
