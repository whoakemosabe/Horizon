plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// One fixed key signs every release, so each APK installs over the last one. It is never in the
// repo: CI decodes it from the KEYSTORE_B64 secret. Without it, the build is debug-signed.
val releaseKeystore = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file(it) }
val storePass: String? = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val signed = releaseKeystore?.exists() == true && storePass != null
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "live.forza.horizon"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "live.forza.horizon"
        minSdk = 33 // AGSL shaders
        targetSdk = 37
        versionCode = runNumber
        versionName = "0.1.$runNumber"
    }

    signingConfigs {
        if (signed) create("release") {
            storeFile = releaseKeystore
            storeType = "PKCS12"
            storePassword = storePass
            keyAlias = "horizon"
            keyPassword = storePass
        }
    }

    sourceSets["main"].assets.directories += "../licenses"

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (signed) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
    implementation(libs.coroutines.android)
    implementation(libs.backdrop)
    implementation(libs.kyant.shapes)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
