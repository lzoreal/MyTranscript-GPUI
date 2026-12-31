import java.io.File
import java.util.Properties
import org.gradle.api.Project

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

val sharedAndroidAssetsDir = layout.buildDirectory.dir("generated/shared-assets")
val syncSharedAndroidAssets = tasks.register<Copy>("syncSharedAndroidAssets") {
    // 只共享 audio-plugins 等真正需要的资产；电台目录种子与年度榜单不再打进 APK（改为线上更新）。
    from(rootProject.file("../assets")) {
        include("audio-plugins/**")
    }
    into(sharedAndroidAssetsDir)
}

// 发布 workflow 通过环境变量注入 tag 对应的版本号（versionCode = major*10000 + minor*100 + patch）；
// 本地构建用下面默认值。自动更新按两者比较新旧，发版时不要回退 versionCode。
val appVersionName = providers.environmentVariable("MYT_VERSION_NAME").orNull?.trim()?.takeIf { it.isNotEmpty() } ?: "0.1.1"
val appVersionCode = providers.environmentVariable("MYT_VERSION_CODE").orNull?.trim()?.toIntOrNull() ?: 2
// 固定发布签名：CI 从 GitHub Secrets 还原 android/keystore.properties + keystore/release.jks；
// 本地未配置时回退 debug 签名（与当前 CI 使用的密钥同源，保证自动更新可覆盖安装）。
val releaseKeystoreProps = rootProject.file("keystore.properties").takeIf { it.isFile }
val releaseKeystore = releaseKeystoreProps?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

android {
    namespace = "com.myt.cover"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.myt.cover"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    // 发布包按 ABI 分离：真机 arm64-v8a 与模拟器/桌面 x86_64 各出独立 APK，不再打含旧 ABI 的胖包。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // 有固定发布 keystore 配置时优先使用；本地缺省回退 debug 签名（同一密钥，可直接覆盖安装）。
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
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
            // 多端共享的轻量资产（audio-plugins）由构建任务过滤复制；不再打包 assets/radio/* 与 year-end-lists.json。
            assets.srcDir(sharedAndroidAssetsDir.get().asFile)
        }
    }

    tasks.matching {
        it.name != "syncSharedAndroidAssets" &&
            (it.name.contains("Assets", ignoreCase = true) || it.name.contains("Lint", ignoreCase = true))
    }.configureEach {
        dependsOn(syncSharedAndroidAssets)
    }

    // Robolectric 界面测试需要合并后的资源与资产（真实目录/封面资源）。
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// 本机已有 Robolectric 的 SDK 36 运行时（~/.m2）时离线解析，避免每次测试再联网拉 210MB 的 android-all；
// 其他机器缺该文件时回退到 Robolectric 默认联网下载。
tasks.withType<Test>().configureEach {
    val roboDir = File(
        System.getProperty("user.home"),
        ".m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-2-i7"
    )
    if (File(roboDir, "android-all-instrumented-16-robolectric-13921718-2-i7.jar").isFile) {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", roboDir.absolutePath)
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

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // 真实液态玻璃后景采样/模糊/折射/内阴影管线（Apache-2.0，版本按当前 Compose 1.9.4 对齐）。
    implementation("io.github.kyant0:backdrop:1.0.0")

    implementation("androidx.media3:media3-exoplayer:1.8.1")
    // HLS 电台流（.m3u8）：DefaultMediaSourceFactory 通过反射加载 HlsMediaSource，缺模块会 ClassNotFoundException。
    implementation("androidx.media3:media3-exoplayer-hls:1.8.1")
    implementation("androidx.media3:media3-session:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")

    implementation("com.alphacephei:vosk-android:0.3.75")
    // HyperOS 焦点通知短时 XMSF 校验旁路（Apache-2.0，仅调用未公开的 updateAurogonUidRule）。
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // 界面冒烟：Robolectric 跑真实 Compose 组合（本机无可用模拟器/真机时的页面验收证据）。
    // 只跑 LEGACY 图形模式（语义树/点击断言，不做像素截图），不拉 165MB 的 nativeruntime-dist-compat；
    // android-all 运行时取本机已有的 SDK 36 instrumented 包（~/.m2），不重复下载。
    // ui-test-manifest 声明 ComponentActivity，Robolectric 走 debug 合并清单解析宿主 Activity，故挂在 debugImplementation。
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1") {
        exclude(group = "org.robolectric", module = "nativeruntime-dist-compat")
    }
}


