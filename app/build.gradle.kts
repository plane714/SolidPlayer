import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// ── 固定发布签名 ──────────────────────────────────────────────
// 密钥库与口令放在根目录 keystore.properties（已在 .gitignore 排除，不入库）。
// 固定同一把密钥：每次打包签名一致，才能覆盖安装、不丢数据；
// 缺该文件时回退到 debug 签名（仅本机可安装验证用）。
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val hasReleaseSigning = keystoreProps.getProperty("storeFile") != null

android {
    namespace = "com.solidplayer"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.solidplayer"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 34
        versionName = "0.5.23"
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // 优先用固定发布签名（keystore.properties）；没有就退回 debug 签名。
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.jvmTarget.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.jvmTarget.get())
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // 可选：只出单一 ABI 的包（`-PtargetAbi=arm64-v8a`）。
    //
    // 为什么不直接配死 `splits.abi`：默认产物必须是**通用包** ——
    // 单独发出去装到别人机器上时，谁也不知道对面是 arm64 还是 32 位。
    // 只有显式传参时才切分出单 ABI 包，行为与不传参时完全一致。
    //
    // 注意体积收益极小：本项目的 native 只有 `libandroidx.graphics.path.so` 与
    // `libdatastore_shared_counter.so` 两个小库（四个 ABI 加起来约 74 KB），
    // 播放内核走系统编解码器、没有自带 so。所以这个开关的意义是「按 ABI 分发」，
    // 不是「显著减小体积」。
    val targetAbi = providers.gradleProperty("targetAbi").orNull
    if (targetAbi != null) {
        splits {
            abi {
                isEnable = true
                reset()
                include(targetAbi)
                isUniversalApk = false
            }
        }
    }
}

dependencies {
    implementation(project(":core:player"))
    implementation(project(":core:danmaku"))
    implementation(project(":core:data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    // 播放
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    // 媒体会话 + 媒体通知：系统控制中心 / 通知栏里的播放控件（见 PlaybackMediaSession）
    implementation(libs.androidx.media3.session)

    // DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
