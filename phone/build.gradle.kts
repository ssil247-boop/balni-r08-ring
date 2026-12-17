plugins {
    id("com.android.application")
}

// 서명 키: 안경 앱(:app)과 같은 방식을 쓴다 — 환경변수 BALNI_KEYSTORE, 없으면 표준 debug 키.
val keystorePath = System.getenv("BALNI_KEYSTORE")
    ?: (System.getProperty("user.home") + "/.android/debug.keystore")
val keystoreFile = file(keystorePath)

android {
    namespace = "com.balni.r08ring.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.balni.r08ring.phone"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.4"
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
            signingConfig = if (keystoreFile.exists()) {
                signingConfigs.getByName("balni")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(project(":spp"))
    testImplementation("junit:junit:4.13.2")
}
