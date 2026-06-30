import java.util.Properties

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.pfa.droneplanner"
    compileSdk = 36              // ← doit rester 36 pour AndroidX

    defaultConfig {
        applicationId = "com.pfa.droneplanner"
        minSdk = 24
        targetSdk = 31           // ← 31 pour compatibilité SDK DJI v4
        versionCode = 1
        versionName = "1.0"
        multiDexEnabled = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["DJI_API_KEY"] =
            localProperties.getProperty("DJI_API_KEY", "")
        manifestPlaceholders["GOOGLE_MAPS_KEY"] =
            localProperties.getProperty("GOOGLE_MAPS_KEY", "")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            pickFirsts += "dji/thirdparty/okhttp3/internal/publicsuffix/publicsuffixes.gz"
            excludes += "META-INF/rxjava.properties"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/*.kotlin_module"
        }
        jniLibs {
            pickFirsts += "**/libdjivideo.so"
            pickFirsts += "**/libSDKRelativeJNI.so"
            pickFirsts += "**/libFRCorkscrew.so"
            pickFirsts += "**/libUpgradeVerify.so"
            pickFirsts += "**/libdjisdk.so"
        }
    }
}

dependencies {
    // ── DJI SDK ─────────────────────────────────────────────────────────────
    compileOnly("com.dji:dji-sdk-provided:4.16.2")
    implementation("com.dji:dji-sdk:4.16.2") {
        exclude(group = "com.mapbox.mapboxsdk")
    }

    // ── Core ─────────────────────────────────────────────────────────────────
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("androidx.multidex:multidex:2.0.1")

    // ── UI ───────────────────────────────────────────────────────────────────
    implementation("com.google.android.gms:play-services-maps:18.2.0")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("com.google.android.material:material:1.12.0")

    // ── Compose + KTX ────────────────────────────────────────────────────────
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}