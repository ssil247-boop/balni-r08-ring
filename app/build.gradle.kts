plugins {
    id("com.android.application")
}

// 서명 키: 환경변수 BALNI_KEYSTORE 가 있으면 그 키를, 없으면 표준 debug 키를 쓴다.
val keystorePath = System.getenv("BALNI_KEYSTORE")
    ?: (System.getProperty("user.home") + "/.android/debug.keystore")
val keystoreFile = file(keystorePath)

android {
    namespace = "com.balni.r08ring"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.balni.r08ring"
        minSdk = 28
        targetSdk = 34
        versionCode = 10
        versionName = "1.9"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("balni") {
                storeFile = keystoreFile
                storePassword = System.getenv("BALNI_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("BALNI_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("BALNI_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        release {
            // 개인용 빌드 — 이전 Balni 앱과 같이 안드로이드 디버그 키로 서명한다.
            signingConfig = if (keystoreFile.exists()) {
                signingConfigs.getByName("balni")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(project(":spp"))
    testImplementation("junit:junit:4.13.2")
}
