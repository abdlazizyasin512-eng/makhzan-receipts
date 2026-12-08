import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// يُمرَّران من CI من وسم الإصدار (انظر tools/version.sh). الرقم يجب أن يزيد في كل إصدار.
val appVersionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
val appVersionName = (findProperty("versionName") as String?) ?: "0.0.1-dev"
val keystorePath: String? = System.getenv("KEYSTORE_PATH")
// owner/repo على GitHub لفحص التحديث من الإعدادات. يُمرَّر من CI. فارغ = الفحص غير مُعدّ.
val updateRepo = (findProperty("updateRepo") as String?) ?: ""

android {
    namespace = "app.makhzan.receipts"
    compileSdk = 36

    defaultConfig {
        // لا يتغير بعد أول إصدار: تغييره يجعل الهاتف يعده تطبيقاً آخر فلا تُحفظ البيانات.
        applicationId = "app.makhzan.receipts"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // يُفعَّل لاحقاً بعد اختبار على جهاز
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { checkReleaseBuilds = false }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation("app.cash.sqldelight:android-driver:2.4.1")
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")   // FileProvider
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
