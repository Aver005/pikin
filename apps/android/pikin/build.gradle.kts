import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключи Firebase лежат мимо репозитория. Без них всё соберётся, но телефон не будет просыпаться сам.
val firebase: Map<String, String> = rootProject.file("../../secrets/google-services.json").takeIf { it.exists() }?.let { file ->
    val json = JsonSlurper().parse(file) as Map<*, *>
    val project = json["project_info"] as Map<*, *>
    val client = (json["client"] as List<*>).first() as Map<*, *>
    val app = client["client_info"] as Map<*, *>
    val key = (client["api_key"] as List<*>).first() as Map<*, *>
    mapOf("APP" to app["mobilesdk_app_id"], "KEY" to key["current_key"], "PROJECT" to project["project_id"], "SENDER" to project["project_number"])
        .mapValues { it.value.toString() }
}.orEmpty()

android {
    namespace = "ru.kiviuly.pikin"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    // Отправку, начатую человеком, Android умеет не прерывать с 14-й версии.
    defaultConfig {
        minSdk = 34
        listOf("APP", "KEY", "PROJECT", "SENDER").forEach { buildConfigField("String", "FIREBASE_$it", "\"${firebase[it].orEmpty()}\"") }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("androidx.media3:media3-effect:1.8.0")
    implementation("com.google.firebase:firebase-messaging:25.0.1")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
}
