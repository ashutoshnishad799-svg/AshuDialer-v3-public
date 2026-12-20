plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Ashu Contacts: the separate contacts app that ships next to Ashu Dialer (and inside the Ashu Dialer module).
android {
    namespace = "com.ashudialer.contacts"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ashudialer.contacts"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
        vectorDrawables { useSupportLibrary = true }
        resourceConfigurations += listOf("en")
    }

    // Same signing key as Ashu Dialer (the GitHub build passes the same -P properties to every module).
    signingConfigs {
        create("release") {
            val ksFile = project.findProperty("ASHU_RELEASE_STORE_FILE") as String?
            val ksPass = project.findProperty("ASHU_RELEASE_STORE_PASSWORD") as String?
            val keyAliasProp = project.findProperty("ASHU_RELEASE_KEY_ALIAS") as String?
            val keyPass = project.findProperty("ASHU_RELEASE_KEY_PASSWORD") as String?
            if (ksFile != null && ksPass != null && keyAliasProp != null && keyPass != null) {
                // The GitHub build restores the keystore into app/ (the path is relative to that module), so look there too.
                val local = file(ksFile)
                storeFile = if (local.exists()) local else rootProject.file("app/$ksFile")
                storePassword = ksPass
                keyAlias = keyAliasProp
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            // Small APK: R8 removes every unused class (most of the icon pack and Compose) and the resource shrinker drops
            // everything nothing refers to. This app has no reflection of its own, so nothing needs to be kept by hand.
            isMinifyEnabled = !project.hasProperty("contactsNoMinify")
            isShrinkResources = !project.hasProperty("contactsNoMinify")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (signingConfigs.getByName("release").storeFile?.exists() == true) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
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
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Build metadata and a debugging helper that nothing reads at run time: a few hundred KB less.
            excludes += "DebugProbesKt.bin"
            excludes += "/kotlin/**"
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/*.kotlin_module"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    // The core icon pack (Add, Call, Close, ...) is small. The "extended" pack is ~30 MB and is NOT used any more: the three icons
    // that were only in it are drawn in ContactIcons.kt.
    implementation("androidx.compose.material:material-icons-core")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
