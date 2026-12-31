plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val rawTmdbToken = providers.gradleProperty("MOVIEWORLD_TMDB_TOKEN").orNull ?: ""
val escapedTmdbToken = rawTmdbToken
    .trim()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.pfkfkvid.movieworld"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pfkfkvid.movieworld"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "2.0"

        // Set MOVIEWORLD_TMDB_TOKEN in ~/.gradle/gradle.properties or GitHub Actions Secrets
        buildConfigField("String", "TMDB_TOKEN", "\"$escapedTmdbToken\"")
        buildConfigField("boolean", "HAS_TMDB_TOKEN", "${escapedTmdbToken.isNotBlank()}")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
