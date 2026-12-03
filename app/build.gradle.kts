plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "jp.omi.picsoverlay"
    compileSdk = 34

    defaultConfig {
        applicationId = "jp.omi.picsoverlay"
        minSdk = 24
        targetSdk = 34
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("VERSION_CODE") ?: "1")
    }

    // 署名の鍵はリポジトリに置いてある（個人で入れるだけのアプリなので）。毎回同じ鍵で署名するので、上書きインストールできる
    signingConfigs {
        create("rel") {
            storeFile = rootProject.file("signing/pics.jks")
            storePassword = "picsoverlay"
            keyAlias = "pics"
            keyPassword = "picsoverlay"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("rel")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
