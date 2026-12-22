import java.io.File
import org.gradle.api.Project

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

android {
    namespace = "com.myt.cover"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.myt.cover"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-mvp"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // 个人本地应用没有自己的发布 keystore：用 debug 签名让 release 包可直接安装/跑 Baseline Profile 生成。
            signingConfig = signingConfigs.getByName("debug")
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    sourceSets {
        getByName("main") {
            // 多端共享：仓库根 assets/ 直接作为 Android 资产源，radio/catalog_seed.json 只维护一份。
            assets.srcDir(rootProject.file("../assets"))
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 规避 baselineprofile 1.5.0 在 AGP 9 旧 DSL 下把 Provider 误登记为 Kotlin 源目录（app/provider(?)）的问题：
// 构建配置完成后剔除不存在的伪目录，只保留真实存在的源码目录。
fun pruneFakeKotlinSrcDirs() {
    val appAndroid = extensions.getByName("android") as com.android.build.api.dsl.ApplicationExtension
    // baselineprofile 1.5.0 的 BuildTypesKt 用反射把 release 的源目录复制给派生变体；AGP 9.3 下
    // getSrcDirs() 集合里混入了未解析的 Provider，Kotlin 会把它当 `app/provider(?)` 路径。
    // 直接反射同一个 getSrcDirs() 集合剔除非法项。
    listOf("nonMinifiedRelease", "benchmarkRelease").forEach { name ->
        val set = appAndroid.sourceSets.findByName(name) ?: return@forEach
        val getter = set.kotlin.javaClass.getDeclaredMethod("getSrcDirs").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val raw = getter.invoke(set.kotlin) as? Set<Any?> ?: return@forEach
        val valid = raw.filterIsInstance<File>().filter { !it.path.contains('?') }
        if (valid.size != raw.size) set.kotlin.setSrcDirs(valid)
    }
    // Android 源集同步到 KGP 的 KotlinSourceSet 发生在 afterEvaluate 阶段，这里再按同一规则清理一次。
    kotlin.sourceSets.forEach { set ->
        val dirSet = set.kotlin
        val getter = dirSet.javaClass.getMethod("getSrcDirs")
        @Suppress("UNCHECKED_CAST")
        val raw = getter.invoke(dirSet) as? Set<Any?> ?: return@forEach
        val valid = raw.filterIsInstance<File>().filter { !it.path.contains('?') }
        if (valid.size != raw.size) {
            dirSet.javaClass.getMethod("setSrcDirs", Iterable::class.java).invoke(dirSet, valid)
        }
    }
}
gradle.projectsEvaluated { pruneFakeKotlinSrcDirs() }

// 输出 Compose 编译器指标/可跳过性报告到 build 目录，作为重组回归的量化基线（不随仓库提交）。
composeCompiler {
    metricsDestination.set(layout.buildDirectory.dir("compose-metrics"))
    reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    // 显式声明 profileinstaller，release 包安装随包下发的 baseline-prof.txt。
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    baselineProfile(project(":baselineprofile"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.media3:media3-exoplayer:1.8.1")
    // HLS 电台流（.m3u8）：DefaultMediaSourceFactory 通过反射加载 HlsMediaSource，缺模块会 ClassNotFoundException。
    implementation("androidx.media3:media3-exoplayer-hls:1.8.1")
    implementation("androidx.media3:media3-session:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")

    implementation("com.alphacephei:vosk-android:0.3.75")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

