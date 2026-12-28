plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

android {
    namespace = "maison.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.maison.centre"
        minSdk = 26
        targetSdk = 36
        versionCode = 38
        versionName = "0.112 (essai alarme et tâches)"
        // Les bibliothèques d'appel et de réseau privé n'existent que pour ces processeurs, ceux des téléphones et tablettes.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        // Identifie l'application Ohme auprès de son service. Gardée hors du dépôt, qui est public.
        buildConfigField("String", "OHME_CLE", "\"${System.getenv("OHME_CLE") ?: ""}\"")
        // De même pour l'application Stiga : clé, certificat et clé de liaison séparés par des barres.
        buildConfigField("String", "STIGA_CLE", "\"${System.getenv("STIGA_CLE") ?: ""}\"")
        buildConfigField("String", "PIECES", "\"\"")
    }

    // Même clé à chaque version : sans elle, une mise à jour obligerait à désinstaller l'application.
    signingConfigs {
        create("maison") {
            storeFile = rootProject.file("maison.jks")
            storePassword = System.getenv("MAISON_CLE") ?: ""
            keyAlias = "maison"
            keyPassword = System.getenv("MAISON_CLE") ?: ""
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Noms des pièces de la famille, séparés par des barres. Gardés hors du dépôt, qui est public.
            buildConfigField("String", "PIECES", "\"${System.getenv("PIECES") ?: ""}\"")
            signingConfig = signingConfigs.getByName("maison")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Le modèle de sons est lu directement dans le fichier d'installation.
    androidResources { noCompress += "tflite" }
    // Bibliothèque Tailscale compressée dans le fichier d'installation : moitié moins à télécharger.
    packaging { jniLibs.useLegacyPackaging = true; resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF" }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxParallelForks = 2 }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":socle"))
    implementation(files("libs/tunnel.aar")) // Fabriquée par distance/construire.sh.
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("org.tensorflow:tensorflow-lite:2.17.0") // Reconnaissance du bruit de verre brisé, sur l'appareil.
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("junit:junit:4.13.2")
}
