import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional signing credentials live in private/signing.env (git-ignored, never committed).
// Without them the release APK is built unsigned.
val signingProps = Properties().apply {
    val f = rootProject.file("private/signing.env")
    if (f.isFile) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.rhineix.nexscope"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.rhineix.nexscope"
        minSdk = 26
        targetSdk = 36
        // CI passes these from the release tag; defaults match v2.11.0.
        versionCode = project.findProperty("APP_VERSION_CODE")?.toString()?.toInt() ?: 21100
        versionName = project.findProperty("APP_VERSION_NAME")?.toString() ?: "2.11.0"
        ndk { abiFilters.add("arm64-v8a") }
    }

    signingConfigs {
        create("release") {
            val ks = rootProject.file("private/RHine.jks")
                .takeIf { it.isFile } ?: rootProject.file("private/nexmem.jks")
            if (ks.isFile) {
                storeFile = ks
                storePassword = signingProps.getProperty("STOREPASS")
                    ?: signingProps.getProperty("KEYSTORE_PASSWORD")
                keyAlias = signingProps.getProperty("ALIAS")
                    ?: signingProps.getProperty("KEY_ALIAS")
                keyPassword = signingProps.getProperty("KEYPASS")
                    ?: signingProps.getProperty("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (signingConfigs.getByName("release").storeFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            if (signingConfigs.getByName("release").storeFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true }
    lint { abortOnError = false; checkReleaseBuilds = false }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

// Native root helper: compiled from helper/nexscope_helper.cpp into assets.
val buildHelper = tasks.register<Exec>("buildHelper") {
    val sdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: "${System.getProperty("user.home")}/Android/Sdk"
    // Prefer the pinned NDK, otherwise use the newest installed one.
    val ndkRoot = File(sdk, "ndk")
    val ndkDir = File(ndkRoot, "28.2.13676358").takeIf { it.isDirectory }
        ?: ndkRoot.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
        ?: error("No Android NDK found under $ndkRoot — install ndk;28.2.13676358")
    val clang = "${ndkDir.absolutePath}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++"
    inputs.file(rootProject.file("helper/nexscope_helper.cpp"))
    outputs.file(layout.projectDirectory.file("src/main/assets/nexscope-helper"))
    commandLine(
        clang, "-O2", "-std=c++17", "-static-libstdc++", "-ldl", "-s",
        "-o", layout.projectDirectory.file("src/main/assets/nexscope-helper").asFile.absolutePath,
        rootProject.file("helper/nexscope_helper.cpp").absolutePath,
    )
}

// In-process ARM64 time-scale hook library: compiled from helper/nexscope_speed.cpp into assets.
val buildSpeedLib = tasks.register<Exec>("buildSpeedLib") {
    val sdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: "${System.getProperty("user.home")}/Android/Sdk"
    val ndkRoot = File(sdk, "ndk")
    val ndkDir = File(ndkRoot, "28.2.13676358").takeIf { it.isDirectory }
        ?: ndkRoot.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
        ?: error("No Android NDK found under $ndkRoot — install ndk;28.2.13676358")
    val clang = "${ndkDir.absolutePath}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++"
    inputs.file(rootProject.file("helper/nexscope_speed.cpp"))
    outputs.file(layout.projectDirectory.file("src/main/assets/libnexscope_speed.so"))
    commandLine(
        clang, "-O2", "-std=c++17", "-shared", "-fPIC", "-static-libstdc++",
        "-Wl,-soname,libnexscope_speed.so", "-ldl", "-s",
        "-o", layout.projectDirectory.file("src/main/assets/libnexscope_speed.so").asFile.absolutePath,
        rootProject.file("helper/nexscope_speed.cpp").absolutePath,
    )
}
tasks.named("preBuild") { dependsOn(buildHelper, buildSpeedLib) }

dependencies {
    val coui = "2.3.0"
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:$coui")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:$coui")
    implementation("io.github.suqi8.coui.kmp:coui-icons-android:$coui")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:$coui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.core:core-ktx:1.19.1")
}
