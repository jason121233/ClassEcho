import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Kotlin 2.3+ 使用 compilerOptions DSL 替代废弃的 kotlinOptions
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 发布签名配置（可选，不落密文到仓库）。
//
// 在仓库根目录放一份 keystore.properties（已 gitignore）即可启用 release 签名：
//   storeFile=eye-release.jks        # 相对仓库根目录，或绝对路径
//   storePassword=...
//   keyAlias=eye
//   keyPassword=...
//
// 文件不存在时 release 包保持未签名（与历史行为一致），CI 仍可只做构建验证。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
// 取值提到 DSL 之外：signingConfig 作用域里的 get 会解析到 ExtensionContainer.get
val releaseStoreFile = keystoreProperties.getProperty("storeFile")
val releaseStorePassword = keystoreProperties.getProperty("storePassword")
val releaseKeyAlias = keystoreProperties.getProperty("keyAlias")
val releaseKeyPassword = keystoreProperties.getProperty("keyPassword")
val releaseStoreType = keystoreProperties.getProperty("storeType") ?: "PKCS12"

// 同一次提交要产出两种包（全量版 / 精简版），用属性区分输出文件名：
//   -PclassEchoApkName=ClassEcho-v1.7.1-full.apk
val configuredApkName =
    (project.findProperty("classEchoApkName") as String?) ?: "ClassEcho-v1.7.1.apk"

android {
    namespace = "io.github.ztfang.eye"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.ztfang.eye"
        // 28 起：与本地 LLM AAR（net.ladenthin.llama）的 minSdk 对齐，
        // 不再用 tools:overrideLibrary 强绕。API 24–27 属于从未验证区间，直接排除。
        minSdk = 28
        targetSdk = 36
        versionCode = 26
        versionName = "1.8.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 反馈邮件收件人：只写在本地 feedback.properties（已 gitignore），不进仓库。
        // 缺省为空时，反馈按钮回退到旧的问卷星链接，不会出现“收件人为空”的邮件草稿。
        val feedbackProps =
            Properties().apply {
                rootProject
                    .file("feedback.properties")
                    .takeIf { it.exists() }
                    ?.inputStream()
                    ?.use { load(it) }
            }
        val feedbackTo = (feedbackProps.getProperty("to") ?: "").trim()
        buildConfigField("String", "FEEDBACK_TO", "\"$feedbackTo\"")
        // 只发 arm64-v8a。
        //
        // llama.cpp 只产出 arm64 变体，armeabi-v7a 里缺 libllama/libggml*/libmtmd/libjllama
        // 共 13 个 .so —— 32 位机装得上、一碰本地模型就 UnsatisfiedLinkError。
        // 与其发一个半残的 32 位包，不如直接声明只支持 arm64（本地大模型本来也需要 arm64）。
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = releaseStoreFile?.let { rootProject.file(it) }
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                storeType = releaseStoreType
            }
        }
    }
    buildTypes {
        release {
            // 开源版本：开启 R8 缩减+优化（移除未用代码/资源），关闭重度混淆
            // 防逆向目的因源码公开已失效，保留主要为缩减 APK 体积与 R8 优化
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 未配置 keystore.properties 时为 null → 沿用未签名行为
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    // 内置大模型：onnx/tokens 已是二进制或纯文本，再压缩收益极低，
    // 关闭压缩可显著缩短首次启动时 AssetManager 流式解压时间，也避免超大 deflate 流。
    androidResources {
        noCompress += listOf("onnx", "txt", "gguf")
    }

    // 自定义APK输出文件名（全量版 / 精简版通过 -PclassEchoApkName 区分）
    applicationVariants.all {
        outputs.all {
            if (this is com.android.build.gradle.internal.api.ApkVariantOutputImpl) {
                outputFileName = configuredApkName
            }
        }
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    // OkHttp（AppModule 中提供共享 OkHttpClient 单例）
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
}

