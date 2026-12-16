plugins {
    id("com.android.application")
}

val runNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

// Branded build for a client: gradle assembleRelease -PappName="SSV Bot" -PappId=ssv
// (the GitHub "Build APK" workflow sets these from its Run-workflow form)
fun prop(k: String) = (project.findProperty(k) as String?)?.trim().orEmpty()
val brandName = prop("appName").ifEmpty { "VisionCraft AI" }
val brandId = prop("appId").lowercase().replace(Regex("[^a-z0-9]"), "").let { if (it.isNotEmpty() && it[0].isDigit()) "a$it" else it }
fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "\\'").replace("\"", "\\\"")

android {
    namespace = "com.visioncraft.waai"
    compileSdk = 35

    defaultConfig {
        applicationId = if (brandId.isEmpty()) "com.visioncraft.waai" else "com.visioncraft.waai.$brandId"
        minSdk = 26
        targetSdk = 34
        versionCode = runNo
        versionName = "1.0.$runNo"
        resValue("string", "app_name", xml(brandName))
        resValue("string", "service_name", xml("$brandName – WhatsApp auto-reply"))
        resValue("string", "autosend_name", xml("$brandName – send product photos"))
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
