plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Chiffrements des anciens robots, retirés d'Android.
    implementation("org.bouncycastle:bctls-jdk18on:1.82")
    testImplementation(kotlin("test"))
    // La bibliothèque de chiffrement d'Android, pour essayer les liaisons comme sur la tablette.
    testImplementation("org.conscrypt:conscrypt-openjdk-uber:2.5.2")
}

tasks.test { useJUnitPlatform() }
