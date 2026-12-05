import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.3.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.0"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "io.github.ztfang.eye"
version = "2.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets {
        main {
            kotlin.srcDir("../domain/src/main/kotlin")
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.json:json:20240303")

    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
    implementation("javax.inject:javax.inject:1")
    implementation("net.java.dev.jna:jna:5.15.0")
    implementation("net.java.dev.jna:jna-platform:5.15.0")

    // sherpa-onnx Windows x64 原生库（onnxruntime.dll + sherpa-onnx-jni.dll）
    implementation(files("libs/sherpa-onnx-native-lib-win-x64-2.0.3.jar"))

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.register<JavaExec>("smokeAsr") {
    group = "verification"
    description = "验证 Windows 原生库 + X-ASR + Silero VAD"
    mainClass.set("io.github.ztfang.eye.desktop.SmokeKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("devCheck") {
    group = "verification"
    description = "验证 WAV 录音、SQLite 仓储、DPAPI 设置加密、总结编解码"
    mainClass.set("io.github.ztfang.eye.desktop.DevCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("micCheck") {
    group = "verification"
    description = "列出麦克风并采集 2 秒，验证输入链路"
    mainClass.set("io.github.ztfang.eye.desktop.MicCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register("collectRuntimeLibs") {
    group = "distribution"
    description = "收集运行时依赖，供 jpackage 打 app-image（同名不同 group 的 jar 自动改名）"
    doLast {
        val dir = layout.buildDirectory.dir("package-libs").get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        val used = mutableSetOf<String>()
        fun targetFor(file: File): File {
            var candidate = File(dir, file.name)
            if (candidate.name in used) {
                val suffix = Integer.toHexString(file.parentFile.name.hashCode())
                candidate = File(dir, "${file.nameWithoutExtension}-$suffix.${file.extension}")
            }
            used += candidate.name
            return candidate
        }
        configurations.runtimeClasspath.get().forEach { file ->
            if (file.isFile) file.copyTo(targetFor(file), overwrite = true)
        }
        tasks.jar.get().archiveFile.get().asFile.copyTo(File(dir, "class-echo-desktop-2.0.0.jar"), overwrite = true)
    }
}

tasks.register<JavaExec>("sessionE2E") {
    group = "verification"
    description = "端到端：WAV 回放 → VAD → ASR → 字幕落库 → 录音 → Markdown"
    mainClass.set("io.github.ztfang.eye.desktop.SessionE2EKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
    jvmArgs("-Dfile.encoding=UTF-8")
}

compose.desktop {
    application {
        mainClass = "io.github.ztfang.eye.desktop.MainKt"
        jvmArgs +=
            listOf(
                "--enable-native-access=ALL-UNNAMED",
                "-Dfile.encoding=UTF-8",
            )

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "ClassEcho"
            packageVersion = "2.0.0"
            description = "课堂回声 Windows 版 · 实时字幕 / 自动答题 / 课堂录音"
            vendor = "ClassEcho"
            windows {
                menuGroup = "ClassEcho"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "9f2c7d61-6a45-4f0e-9c2b-3a7d51e8b0c4"
            }
            // JDK 27 的 jlink 可裁剪运行时；桌面版只用 java.desktop / java.net.http 等基础模块
            modules(
                "java.desktop",
                "java.logging",
                "java.sql",
                "java.naming",
                "java.xml",
                "java.prefs",
                "java.datatransfer",
                "jdk.unsupported",
                "java.management",
                "java.security.jgss",
                "jdk.crypto.ec",
            )
        }
    }
}
