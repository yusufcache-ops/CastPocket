plugins {
    alias(libs.plugins.android.application)
}

// CI her derlemede sürüm numarasını artırır (GitHub Actions run numarası).
val buildNumber = (System.getenv("CP_BUILD_NUMBER") ?: "1").toInt()
// Güncellemelerin indirileceği public GitHub deposu ("sahip/depo").
val updateRepo = (project.findProperty("cp.updateRepo") as String?) ?: "yusufcache-ops/CastPocket"

android {
    namespace = "com.castpocket.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.castpocket.app"
        minSdk = 29      // Android 10
        targetSdk = 37   // Android 17
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    // Güncellemenin kurulabilmesi için her sürüm aynı anahtarla imzalanmalı.
    // Anahtar CI'da GitHub secret'tan gelir; yoksa (yerel derleme) debug anahtarı kullanılır.
    val keystorePath = System.getenv("CP_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("castpocket") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("CP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CP_KEY_ALIAS")
                keyPassword = System.getenv("CP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null) signingConfigs.getByName("castpocket")
                            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.viewpager2) // sayfalar arası kaydırma
    implementation(libs.rootencoder)
    // Düzeltilmiş WHIP istemcisi (com.castpocket.whip) için; RootEncoder zaten bunları getiriyor.
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.bouncycastle.bctls)
    implementation(libs.bouncycastle.bcpkix)
    // Yüz kamerası penceresi
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
}
