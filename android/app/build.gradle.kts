plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Creste la fiecare compilare de pe GitHub, ca APK-ul nou sa se instaleze peste cel vechi.
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "ro.iulian.smartworkout"
    compileSdk = 34

    defaultConfig {
        applicationId = "ro.iulian.smartworkout"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    // Cheie fixa in repository, ca la TahoApp: actualizarile merg fara dezinstalare.
    signingConfigs {
        create("comun") {
            storeFile = file("../keystore/smartworkout.jks")
            storePassword = "smartworkout"
            keyAlias = "smartworkout"
            keyPassword = "smartworkout"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("comun") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("comun")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    // Harta OpenStreetMap
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    testImplementation("junit:junit:4.13.2")
}
