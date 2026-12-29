plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    // Glance 的 @Composable 需要 Compose 编译器插件（仅编译器插件，不引 Compose UI 框架）
    alias(libs.plugins.kotlin.compose)
}

// 签名密钥来自环境变量（CI 从 GitHub Actions secret 解码到 $RUNNER_TEMP）。
// ⛔ 绝不要把 keystore 提交进仓库：旧版用的是公开 debug key（口令 android），
//    任何人都能构造同签名 APK 覆盖安装本 App，直接拿到面板 refreshToken 与网关 API Key。
//    固定签名的目的（覆盖升级不丢数据）由私有密钥同样满足。
val ksFile = System.getenv("AG2A_WIDGET_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val ksStorePass = System.getenv("AG2A_WIDGET_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val ksAlias = System.getenv("AG2A_WIDGET_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val ksKeyPass = System.getenv("AG2A_WIDGET_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasCompanionKey = ksFile != null && ksStorePass != null && ksAlias != null &&
    ksKeyPass != null && file(ksFile).isFile

android {
    namespace = "com.linezys.ag2a.widget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.linezys.ag2a.widget"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.8.5"
    }

    signingConfigs {
        if (hasCompanionKey) {
            create("companion") {
                storeFile = file(ksFile!!)
                storePassword = ksStorePass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        debug {
            // 有私有密钥就用它，保证 dev APK 与模块内 APK 同签名、可互相覆盖升级；
            // 没有则回退 AGP 默认调试签名，本地 assembleDebug 仍然可用。
            if (hasCompanionKey) signingConfig = signingConfigs.getByName("companion")
        }
        release {
            isMinifyEnabled = false
            // release 绝不回退到默认调试签名：宁可构建失败，也不出签名不可信的分发包。
            signingConfig = if (hasCompanionKey) signingConfigs.getByName("companion") else null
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

// ⛔ 守卫必须挂在 packageRelease 上：只挂 assembleRelease 的 doFirst 太晚 ——
//    assemble 是生命周期 task，它的 doFirst 执行时依赖（含 packageRelease）已经跑完，
//    会先产出一个未签名 APK 再失败，本地残留包有被 build_module.py 误打进模块的风险。
tasks.matching {
    it.name == "packageRelease" ||
        it.name.startsWith("assembleRelease") ||
        it.name.startsWith("bundleRelease")
}.configureEach {
    doFirst {
        if (!hasCompanionKey) {
            throw GradleException(
                "缺少伴生 App 签名密钥：需要 AG2A_WIDGET_KEYSTORE_FILE / " +
                    "AG2A_WIDGET_KEYSTORE_PASSWORD / AG2A_WIDGET_KEY_ALIAS / AG2A_WIDGET_KEY_PASSWORD。" +
                    "CI 由 GitHub Actions secret 提供；本地构建请自行导出这四个变量。"
            )
        }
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
