plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Discord's SDK may only be shipped inside an app, so it is not in this repository: CI puts it in libs/ before building.
// Without it the app builds the same, minus Rich Presence.
val discordAar = file("libs/discord_partner_sdk.aar")

android {
    namespace = "com.varispeed.player"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.musivar.player"
        minSdk = 26
        targetSdk = 35
        // Every CI build gets a higher number, so a new APK always installs over the previous one.
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = 100 + run
        versionName = "0.6.$run"
        // yt-dlp (Python) and ffmpeg are big; ship only the 64-bit ARM build that current phones use.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    if (discordAar.exists()) {
        ndkVersion = "27.0.12077973"
        defaultConfig { externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } } }
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
        // The same library comes in with the SDK's package and with the native build.
        packaging { jniLibs { pickFirsts += "**/libdiscord_partner_sdk.so" } }
    }

    // The APK is named MusivaR-<version>.apk.
    applicationVariants.all {
        val variant = this
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = "MusivaR-${variant.versionName}.apk"
        }
    }

    // One fixed key for every build (CI included). Android only installs an update over an app signed with the
    // same key, and a debug key generated fresh on each CI run would break that.
    signingConfigs {
        create("musivar") {
            storeFile = file("musivar.keystore")
            storePassword = "musivar"
            keyAlias = "musivar"
            keyPassword = "musivar"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("musivar") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("musivar")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        // yt-dlp's Python and ffmpeg are unpacked from native libraries at install time.
        jniLibs { useLegacyPackaging = true }
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val media3 = "1.5.1"
    val room = "2.6.1"

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-common:$media3")

    val ytdl = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdl")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdl")

    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    if (discordAar.exists()) implementation(files(discordAar))

    testImplementation("junit:junit:4.13.2")
}
