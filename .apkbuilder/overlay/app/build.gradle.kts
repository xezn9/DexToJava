plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.xezn.liquidfiles"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "27.1.12297006"
    defaultConfig {
        applicationId = "dev.xezn.liquidfiles"
        minSdk = 31
        targetSdk = 37
        // رقم يزيد ويه كل build على GitHub
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "1.$run"
        ndk { abiFilters += "arm64-v8a" }
    }
    // توقيع ثابت: لا تغيّر الملف، وإلا التحديث ما يتنصب فوق القديم
    signingConfigs {
        create("fixed") {
            storeFile = file("liquidfiles.p12")
            storeType = "pkcs12"
            storePassword = "liquidfiles"
            keyAlias = "liquidfiles"
            keyPassword = "liquidfiles"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true; aidl = true }
    // jadx يجيب smali القديم ويانا، وملفاتهم بنفس الأسماء
    packaging {
        resources {
            pickFirsts += setOf("baksmali.properties", "smali.properties")
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }
    androidResources { localeFilters += "ar" }
}
dependencies {
    // ضغط 7z
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    // zip بكلمة سر وتعديل محتواه
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    // محرر dex
    implementation("com.android.tools.smali:smali:3.0.9")
    implementation("com.android.tools.smali:smali-baksmali:3.0.9")
    // عرض Java
    implementation("io.github.skylot:jadx-core:1.4.7")
    implementation("io.github.skylot:jadx-dex-input:1.4.7")
    // توقيع APK بعد التعديل
    implementation("com.android.tools.build:apksig:9.4.1")
    implementation(project(":glasmio-ui"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.animation:animation")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.compose.material:material-icons-extended")
}
