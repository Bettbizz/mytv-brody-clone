import java.util.Properties
import java.util.Base64
import java.io.File

plugins {
    id("com.android.application") version "8.2.2"
    id("org.jetbrains.kotlin.android") version "1.9.22"
}

// Release keystore config (populated from GitHub secrets on CI)
val releaseStoreFile: File? = try {
    val b64 = System.getenv("KEYSTORE_BASE64")
    val alias = System.getenv("KEYSTORE_ALIAS")
    val storePass = System.getenv("KEYSTORE_STOREPASS")
    val keyPass = System.getenv("KEYSTORE_KEYPASS")
    if (b64 == null || alias == null || storePass == null || keyPass == null) {
        println("Release keystore secrets not found, using debug signing")
        null
    } else {
        val file = File(project.buildDir, "bizflix-release.keystore")
        file.parentFile.mkdirs()
        file.writeBytes(Base64.getDecoder().decode(b64))
        // Store props for signingConfig
        project.ext.set("releaseKeyAlias", alias)
        project.ext.set("releaseStorePass", storePass)
        project.ext.set("releaseKeyPass", keyPass)
        println("Release keystore configured successfully at ${file.absolutePath}")
        file
    }
} catch (e: Exception) {
    println("Release keystore setup failed: ${e.message}")
    null
}

val hasReleaseKeystore = releaseStoreFile != null

android {
    namespace = "app.bizflix.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.bizflix.tv"
        minSdk = 26
        targetSdk = 34
        // The owner's Vitron TV is ARMv7. Do not ship unused arm64/x86 FFmpeg
        // binaries in the sideload APK (about 4 MB saved); this app is not a
        // Play multi-ABI package and the target hardware is fixed.
        ndk {
            abiFilters += "armeabi-v7a"
        }
        // CI passes -PbuildNumber=<run number>; keep versionName in sync with the release tag (vNN).
        val buildNumber = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionCode = buildNumber
        versionName = buildNumber.toString()
        // Read TMDB_API_KEY from local.properties
        val localProperties = Properties()
        rootProject.file("local.properties").inputStream().use { localProperties.load(it) }
        val tmdbKey = localProperties.getProperty("TMDB_API_KEY", "")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
    }

    java {
        toolchain {
            languageVersion = JavaLanguageVersion.of(17)
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = releaseStoreFile
                storePassword = project.ext.get("releaseStorePass") as String
                keyAlias = project.ext.get("releaseKeyAlias") as String
                keyPassword = project.ext.get("releaseKeyPass") as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // Also sign debug with release key so updates work seamlessly
            if (hasReleaseKeystore) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Required by the bundled FFmpeg audio decoder (media3 extension).
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.02.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.foundation:foundation-layout")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.tv:tv-material:1.0.1")

    // Playback: ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")
    implementation("androidx.media3:media3-database:1.3.1")
    // Software audio decoders (FFmpeg) so E-AC3/AC3 feeds still play on TVs whose firmware
    // ships no E-AC3 codec. Same media3 version, prebuilt for armeabi-v7a.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.3.1+2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    // Network & Image loading
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // JSON parsing
    implementation("com.google.code.gson:gson:2.10.1")
}
