plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    // Glance 的 @Composable 需要 Compose 编译器插件（仅编译器插件，不引 Compose UI 框架）
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.linezys.ag2a.widget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.linezys.ag2a.widget"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }
}

dependencies {
    // 唯一 UI 框架：Jetpack Glance（不引 Compose UI / 图表库）
    implementation(libs.glance)
    implementation(libs.glance.appwidget)

    // 后台刷新
    implementation(libs.work.runtime.ktx)
    implementation(libs.coroutines.android)

    // 网络 + 存储
    implementation(libs.okhttp)
    implementation(libs.datastore.preferences)

    implementation(libs.core.ktx)
    implementation(libs.activity.ktx)
    implementation(libs.lifecycle.runtime.ktx)
}