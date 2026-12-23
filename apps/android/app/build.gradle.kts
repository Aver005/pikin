import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.kiviuly.pikin.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "ru.kiviuly.pikin"
        minSdk = 34
        targetSdk = 36
        versionCode = 4
        versionName = "0.3.0"
    }
    // Постоянный ключ: новую сборку можно ставить поверх, связка с компом не теряется.
    signingConfigs.getByName("debug") { storeFile = rootProject.file("keystore/debug.keystore") }
    buildTypes {
        // Отладочный Compose заметно тормозит, поэтому на телефон идёт эта сборка.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies { implementation(project(":pikin")) }
