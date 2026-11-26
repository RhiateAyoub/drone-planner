import java.util.Properties

// ╔══════════════════════════════════════════════════════════════╗
// ║ 🔐 PROPRIÉTÉS LOCALES                                      ║
// ║ Clés Google Maps, DJI et signature RELEASE                 ║
// ╚══════════════════════════════════════════════════════════════╝

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")

if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}


// ╔══════════════════════════════════════════════════════════════╗
// ║ 🔌 PLUGINS                                                  ║
// ╚══════════════════════════════════════════════════════════════╝

plugins {
    alias(libs.plugins.android.application)
}


// ╔══════════════════════════════════════════════════════════════╗
// ║ 🤖 CONFIGURATION ANDROID                                    ║
// ╚══════════════════════════════════════════════════════════════╝

android {

    namespace = "com.pfa.droneplanner"

    // Compilation avec les API Android récentes
    compileSdk = 36


    // ──────────────────────────────────────────────────────────
    // 🔎 LINT
    // ──────────────────────────────────────────────────────────

    lint {
        disable += "ExpiredTargetSdkVersion"
        abortOnError = false
    }


    // ──────────────────────────────────────────────────────────
    // 🔐 SIGNATURE RELEASE
    // ──────────────────────────────────────────────────────────

    signingConfigs {

        create("release") {

            val storeFilePath =
                localProperties.getProperty("RELEASE_STORE_FILE")

            if (storeFilePath != null) {

                storeFile =
                    rootProject.file(storeFilePath)

                storePassword =
                    localProperties.getProperty("RELEASE_STORE_PASSWORD")

                keyAlias =
                    localProperties.getProperty("RELEASE_KEY_ALIAS")

                keyPassword =
                    localProperties.getProperty("RELEASE_KEY_PASSWORD")
            }
        }
    }


    // ──────────────────────────────────────────────────────────
    // 📱 COMPATIBILITÉ ANDROID
    // ──────────────────────────────────────────────────────────

    defaultConfig {

        applicationId = "com.pfa.droneplanner"

        // Android 7.0 minimum
        minSdk = 24

        /*
         * TEMPORAIREMENT targetSdk 31
         *
         * On conserve 31 pendant les tests avec DJI Mobile SDK v4.
         * La migration vers targetSdk 36 sera faite séparément.
         */
        targetSdk = 31

        versionCode = 1
        versionName = "1.0"

        multiDexEnabled = true

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"


        // ──────────────────────────────────────────────────────
        // 🚁 DJI API KEY
        // ──────────────────────────────────────────────────────

        manifestPlaceholders["DJI_API_KEY"] =
            localProperties.getProperty(
                "DJI_API_KEY",
                ""
            )


        // ──────────────────────────────────────────────────────
        // 🗺️ GOOGLE MAPS API KEY
        // ──────────────────────────────────────────────────────

        manifestPlaceholders["GOOGLE_MAPS_KEY"] =
            localProperties.getProperty(
                "GOOGLE_MAPS_KEY",
                ""
            )
    }


    // ──────────────────────────────────────────────────────────
    // 🏗️ TYPES DE BUILD
    // ──────────────────────────────────────────────────────────

    buildTypes {

        release {

            isMinifyEnabled = false

            signingConfig =
                signingConfigs.getByName("release")

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
        }


        debug {

            isMinifyEnabled = false

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
        }
    }


    // ──────────────────────────────────────────────────────────
    // ☕ JAVA
    // ──────────────────────────────────────────────────────────

    compileOptions {

        sourceCompatibility =
            JavaVersion.VERSION_11

        targetCompatibility =
            JavaVersion.VERSION_11

        isCoreLibraryDesugaringEnabled = true
    }


    // ──────────────────────────────────────────────────────────
    // 📦 PACKAGING DJI
    // ──────────────────────────────────────────────────────────

    packaging {

        resources {

            pickFirsts +=
                "dji/thirdparty/okhttp3/internal/publicsuffix/publicsuffixes.gz"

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


// ╔══════════════════════════════════════════════════════════════╗
// ║ 📚 DÉPENDANCES                                              ║
// ╚══════════════════════════════════════════════════════════════╝

dependencies {


    // ══════════════════════════════════════════════════════════
    // 🚁 DJI MOBILE SDK V4
    // ══════════════════════════════════════════════════════════

    compileOnly(
        "com.dji:dji-sdk-provided:4.16.2"
    )

    implementation(
        "com.dji:dji-sdk:4.16.2"
    ) {
        exclude(
            group = "com.mapbox.mapboxsdk"
        )
    }


    // ══════════════════════════════════════════════════════════
    // 📷 EXIF / GPS PHOTOS
    // ══════════════════════════════════════════════════════════

    implementation(
        "androidx.exifinterface:exifinterface:1.4.2"
    )


    // ══════════════════════════════════════════════════════════
    // ⚙️ ANDROID CORE
    // ══════════════════════════════════════════════════════════

    coreLibraryDesugaring(
        "com.android.tools:desugar_jdk_libs:2.0.4"
    )

    implementation(
        "androidx.multidex:multidex:2.0.1"
    )


    // ══════════════════════════════════════════════════════════
    // 🗺️ GOOGLE MAPS
    // ══════════════════════════════════════════════════════════

    implementation(
        "com.google.android.gms:play-services-maps:18.2.0"
    )


    // ══════════════════════════════════════════════════════════
    // 🧩 INTERFACE UTILISATEUR
    // ══════════════════════════════════════════════════════════

    implementation(
        "androidx.appcompat:appcompat:1.6.1"
    )

    implementation(
        "androidx.constraintlayout:constraintlayout:2.1.4"
    )

    implementation(
        "com.google.android.material:material:1.12.0"
    )


    // ══════════════════════════════════════════════════════════
    // 📄 JSON
    // ══════════════════════════════════════════════════════════

    implementation(
        "com.google.code.gson:gson:2.10.1"
    )


    // ══════════════════════════════════════════════════════════
    // 🌐 API BACKEND / AGENT IA
    // ══════════════════════════════════════════════════════════

    implementation(
        "com.squareup.retrofit2:retrofit:2.11.0"
    )

    implementation(
        "com.squareup.retrofit2:converter-gson:2.11.0"
    )

    implementation(
        "com.squareup.okhttp3:logging-interceptor:4.12.0"
    )


    // ══════════════════════════════════════════════════════════
    // 🪟 TABLETTES / FOLDABLE / MULTI-FENÊTRE
    // ══════════════════════════════════════════════════════════

    implementation(
        "androidx.window:window:1.5.1"
    )

    implementation(
        "androidx.window:window-java:1.5.1"
    )


    // ══════════════════════════════════════════════════════════
    // 🧪 TESTS
    // ══════════════════════════════════════════════════════════

    testImplementation(
        libs.junit
    )

    androidTestImplementation(
        libs.androidx.junit
    )

    androidTestImplementation(
        libs.androidx.espresso.core
    )
}