plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val ksFile: String? = System.getenv("KEYSTORE_FILE")
val ksPass: String? = System.getenv("KEYSTORE_PASSWORD")

// Version literals live in defaultConfig so F-Droid can read them without
// running Gradle. Keep the deterministic major/minor/patch validation below.
fun versionCodeOf(name: String): Int {
    val parts = name.trim().split(".")
    require(parts.size == 3) { "versionName must be MAJOR.MINOR.PATCH, got '$name'" }
    val numbers = parts.map {
        it.toIntOrNull() ?: error("versionName part is not a number: '$it' in '$name'")
    }
    require(numbers[0] in 0..99 && numbers[1] in 0..99 && numbers[2] in 0..99) {
        "versionName parts must be 0..99, got '$name'"
    }
    return numbers[0] * 10000 + numbers[1] * 100 + numbers[2]
}

android {
    namespace = "app.allbooks"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.allbooks.samlib"
        minSdk = 24
        targetSdk = 35
        versionCode = 415
        versionName = "0.4.15"
        require(versionCode == versionCodeOf(versionName!!)) {
            "versionCode ($versionCode) must match versionCodeOf($versionName)"
        }
        manifestPlaceholders["appLabel"] = "BookMriya SamLib"
    }

    // F-Droid cannot inspect AGP's encrypted dependency metadata.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (ksFile != null && ksPass != null && file(ksFile).exists()) {
            create("shared") {
                storeFile = file(ksFile)
                storePassword = ksPass
                keyAlias = "allbooks"
                keyPassword = ksPass
                // API 24–27 use v2; API 28+ can use v3 with the same key.
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        // Debug підписується стандартним debug-ключем (SEC-04), а
        // релізний ключ — тільки для релізу. Окремий applicationId
        // (B6): debug-APK з CI ставиться поруч із релізом, а не
        // конфліктує з ним («пакет конфліктує з наявним»).
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "BookMriya SamLib debug"
        }
        release {
            // Релізний ключ (shared, з секретів CI): той самий, що
            // v0.1.0–v0.4.2, щоб оновлення ставилися без перевстановлення.
            // Без секретів у CI реліз просто лишається непідписаним.
            signingConfigs.findByName("shared")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

// AGP 8.7's binary ART profiles vary between build environments. Omit them
// from release APKs for reproducibility; debug profiles are unchanged.
// This trades a small first-launch optimisation for reproducible releases.
tasks.matching {
    it.name == "compileReleaseArtProfile" || it.name == "mergeReleaseArtProfile"
}.configureEach {
    enabled = false
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.foundation:foundation")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    testImplementation("junit:junit:4.13.2")
    // Exercise OpdsParser with Android Xml/Html, without production test hooks.
    testImplementation("org.robolectric:robolectric:4.14.1")
    // XmlPullParser для unit-тестів парсерів читалки (на JVM android.util.Xml нема).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // org.json для unit-тестів імпорту копії (у android.jar — лише заглушки).
    testImplementation("org.json:json:20240303")
}
