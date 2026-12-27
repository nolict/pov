plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.pov.browser"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.pov.browser"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0"

        // Dipasang berdampingan dengan versi stabil, dengan data sendiri.
        val nightly = project.hasProperty("nightly")
        if (nightly) applicationIdSuffix = ".nightly"
        manifestPlaceholders["appLabel"] = if (nightly) "Pov Nightly" else "@string/app_name"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = (project.findProperty("RELEASE_STORE_FILE") as String?)?.let { rootProject.file(it) }
            storePassword = project.findProperty("RELEASE_STORE_PASSWORD") as String?
            keyAlias = project.findProperty("RELEASE_KEY_ALIAS") as String?
            keyPassword = project.findProperty("RELEASE_KEY_PASSWORD") as String?
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfigs.findByName("release")?.let { signing ->
                if (signing.storeFile?.exists() == true) signingConfig = signing
            }
        }
    }

    // Logo merah untuk nightly, menimpa warna di src/main.
    if (project.hasProperty("nightly")) sourceSets.getByName("release").res.directories.add("src/nightly/res")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.08.00")

    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    testImplementation("junit:junit:4.13.2")
    // Android gives unit tests only an empty org.json.
    testImplementation("org.json:json:20250517")
}
