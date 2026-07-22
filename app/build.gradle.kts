import java.util.Properties

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

plugins {
    alias(libs.plugins.android.application)
    // Kotlin/Compose retirés : le projet est 100% Java, aucun code Compose n'est utilisé.
}

android {
    namespace = "com.pfa.droneplanner"
    compileSdk = 36              // ← doit rester 36 pour AndroidX

    lint {
        disable += "ExpiredTargetSdkVersion"
        abortOnError = false
    }

    signingConfigs {
        create("release") {
            val storeFilePath = localProperties.getProperty("RELEASE_STORE_FILE")
            if (storeFilePath != null) {
                storeFile = rootProject.file(storeFilePath)
                storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
                keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")
            }
        }
    }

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
            signingConfig = signingConfigs.getByName("release")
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

    // Bloc kotlinOptions retiré : plus aucune source Kotlin dans le module.

    // buildFeatures { compose = true } retiré : aucun écran Compose dans le projet,
    // toutes les activités utilisent des layouts XML classiques (AppCompatActivity).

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

    // Bloc Compose + KTX + BOM entièrement retiré (implementation(libs.androidx.core.ktx),
    // lifecycle-runtime-ktx, activity-compose, compose-bom, compose-ui, compose-ui-graphics,
    // compose-ui-tooling-preview, compose-material3, et leurs équivalents debug/androidTest) :
    // aucune de ces dépendances n'est utilisée.

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}