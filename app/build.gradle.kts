plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.castpocket.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.castpocket.app"
        minSdk = 29      // Android 10
        targetSdk = 37   // Android 17
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
}
