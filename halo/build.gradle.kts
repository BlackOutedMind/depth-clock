plugins {
    id("com.android.application")
}

android {
    namespace = "com.halo.companion"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.halo.companion"
        minSdk = 33
        targetSdk = 37
        versionCode = 5
        versionName = "0.5"
        // Galaxy phones are 64-bit ARM; leaving out the rest keeps ML Kit's libraries small.
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:entity-extraction:16.0.0-beta6")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
