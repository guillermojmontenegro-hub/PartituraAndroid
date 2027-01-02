import com.google.firebase.appdistribution.gradle.firebaseAppDistribution
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.firebase.appdistribution)
}

// Credenciales de firmado release desde keystore.properties (ignorado por git).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Configuración de Firebase App Distribution desde firebase.properties (ignorado por git).
val firebasePropertiesFile = rootProject.file("firebase.properties")
val firebaseProperties = Properties().apply {
    if (firebasePropertiesFile.exists()) {
        firebasePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.guillermomontenegro.cleftone"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.guillermomontenegro.cleftone"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
            // Subida a Firebase App Distribution (solo si hay firebase.properties).
            if (firebasePropertiesFile.exists()) {
                firebaseAppDistribution {
                    appId = firebaseProperties.getProperty("appId")
                    artifactType = "APK"
                    firebaseProperties.getProperty("groups")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { groups = it }
                    firebaseProperties.getProperty("testers")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { testers = it }
                    firebaseProperties.getProperty("releaseNotesFile")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { releaseNotesFile = it }
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Atajo: ./gradlew :app:distribute compila el release firmado y lo sube a Firebase App Distribution.
tasks.register("distribute") {
    group = "distribution"
    description = "Compila el release firmado y lo sube a Firebase App Distribution"
    dependsOn("assembleRelease", "appDistributionUploadRelease")
}