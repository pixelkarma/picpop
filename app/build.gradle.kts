plugins {
    id("com.android.application") version "8.9.1"
    id("org.jetbrains.kotlin.android") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
}

val picPopVersion = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.get().trim()
require(Regex("""(0|[1-9][0-9]{0,3})[.]([0-9]{1,5})""").matches(picPopVersion)) {
    "VERSION must contain a major.minor version"
}
val picPopCode = picPopVersion.substringBefore('.').toInt() * 100_000 + picPopVersion.substringAfter('.').toInt()
require(picPopCode > 0) { "Android version code must be positive" }

android {
    namespace = "com.pixelkarma.picpop"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.pixelkarma.picpop"
        minSdk = 29
        targetSdk = 35
        versionCode = picPopCode
        versionName = picPopVersion
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.foundation:foundation:1.8.2")
    implementation("androidx.compose.ui:ui:1.8.2")
    implementation("androidx.graphics:graphics-path:1.0.1")
    testImplementation("junit:junit:4.13.2")
}
