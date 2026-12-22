import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.aidict.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.aidict.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // 发布签名：密钥库和口令放在仓库外（默认 ~/.aidict-release/keystore.properties），没有时 release 包不签名
    val signingFile = File(System.getenv("AIDICT_KEYSTORE_PROPS") ?: "${System.getProperty("user.home")}/.aidict-release/keystore.properties")
    if (signingFile.isFile) {
        val props = Properties().apply { signingFile.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = File(signingFile.parentFile, props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        // llama.cpp 的 CPU 后端按指令集分成多个 libggml-cpu-*.so，运行时由 ggml_backend_load_all_from_path(nativeLibraryDir)
        // 扫描目录、挑最合适的变体加载；不解压的话该目录是空的（"no backends are loaded"）。llama.cpp 官方 Android 示例同样解压。
        jniLibs.useLegacyPackaging = true
        // 32 位手机算力不够跑离线语音模型（推荐器会提示改用系统 TTS / 在线 API），不打包这部分以减小 APK
        jniLibs.excludes += "lib/armeabi-v7a/libsherpa-onnx-jni.so"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:dict"))
    implementation(project(":core:srs"))
    implementation(project(":core:ai"))
    implementation(project(":core:online"))
    implementation(project(":core:sync"))
    implementation(project(":core:database"))
    implementation(project(":core:llama"))
    implementation(project(":core:speech"))
    // 离线 TTS：onnxruntime 静态链接进 libsherpa-onnx-jni.so（每个 ABI 一个 so），16 KB 对齐
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.tink.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
}
