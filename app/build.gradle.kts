plugins {
    id("com.android.application")
}

val runNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.visioncraft.waai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.visioncraft.waai"
        minSdk = 26
        targetSdk = 34
        versionCode = runNo
        versionName = "1.0.$runNo"
    }

    signingConfigs {
        create("vc") {
            storeFile = file("visioncraft.jks")
            storePassword = System.getenv("KS_PASS") ?: "visioncraft-waai"
            keyAlias = "waai"
            keyPassword = System.getenv("KS_PASS") ?: "visioncraft-waai"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vc")
        }
        debug { signingConfig = signingConfigs.getByName("vc") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")   // reads text + positions from price-list PDFs
}
