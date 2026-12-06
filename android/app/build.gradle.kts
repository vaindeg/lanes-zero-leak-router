plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.lanes.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.lanes.android"
        minSdk = 26
        targetSdk = 36
        // Same version as the macOS release: ./gradlew -PlanesVersion=0.9.0 (Tools/build-apk.sh passes it).
        val ver = (project.findProperty("lanesVersion") as String?) ?: "0.0.0"
        versionName = ver
        versionCode = ver.split(".").map { it.substringBefore("-").toIntOrNull() ?: 0 }.let { p ->
            p.getOrElse(0) { 0 } * 1_000_000 + p.getOrElse(1) { 0 } * 1_000 + p.getOrElse(2) { 0 }
        }.coerceAtLeast(1)
    }
    signingConfigs {
        // The release key lives in this Mac's login keychain (service app.lanes.android-release); Tools/build-apk.sh
        // puts it in a temporary file and passes the path and password here. Never committed, never printed.
        create("release") {
            System.getenv("LANES_KS_FILE")?.let { storeFile = file(it) }
            storePassword = System.getenv("LANES_KS_PASS")
            keyAlias = "lanes"
            keyPassword = System.getenv("LANES_KS_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("LANES_KS_FILE") != null) signingConfig = signingConfigs.getByName("release")
            // Phones are arm64; one ABI keeps the download (and every automatic update) half the size.
            ndk { abiFilters += "arm64-v8a" }
        }
    }
    // The engine library is compressed in the APK: about 20 MB to download instead of 62.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

tasks.withType<Test>().configureEach { System.getenv("LANES_RELEASE_ZIP")?.let { environment("LANES_RELEASE_ZIP", it) } }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation(files("libs/libbox.aar"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
