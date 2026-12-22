import java.util.Properties

// Timeline Plus 模块：由 LSPosed / Vector 加载的 APK，同时也是设置页应用。
plugins {
    alias(libs.plugins.android.application)
}

val appVersionName = rootProject.extra["appVersionName"] as String
val appVersionCode = rootProject.extra["appVersionCode"] as Int

// 发布签名从环境变量读取：本地先 source release-signing/release.env，CI 由仓库 secrets 提供。
// 缺少时照常构建，只是 release 包不签名；设置 REQUIRE_RELEASE_SIGNING=true 时缺少就报错。
val signingEnv = listOf("RELEASE_STORE_FILE", "RELEASE_STORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val canSignRelease = signingEnv.values.all { it != null }
if (providers.environmentVariable("REQUIRE_RELEASE_SIGNING").orNull == "true" && !canSignRelease) {
    throw GradleException("Release signing required, missing: " + signingEnv.filterValues { it == null }.keys)
}

// 高德地图 Key：CI 用 AMAP_API_KEY，本机用 local.properties 的 amap.apiKey（都不入库）。
// 缺少时照常构建，只是轨迹页的地图提示未配置 Key。
val amapApiKey: String = providers.environmentVariable("AMAP_API_KEY").orNull?.takeIf(String::isNotBlank)
    ?: rootProject.file("local.properties").takeIf { it.isFile }?.let { f ->
        val props = Properties()
        f.inputStream().use { props.load(it) }
        props.getProperty("amap.apiKey")?.trim()
    }.orEmpty()
// 安装包文件名，例如 TimelinePlus-v1.0-release.apk
base {
    archivesName.set("TimelinePlus-$appVersionName")
}

android {
    namespace = "io.github.markjoker.timelineplus"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.markjoker.timelineplus"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        manifestPlaceholders["amapApiKey"] = amapApiKey
        // 高德地图的原生库只打包 64 位 ARM：LSPosed / Vector 2.x 的设备基本都是 arm64，
        // 再带 32 位会多出约 13 MB。其他 ABI 上只有轨迹页的地图不可用
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(signingEnv.getValue("RELEASE_STORE_FILE")!!)
                storePassword = signingEnv.getValue("RELEASE_STORE_PASSWORD")
                keyAlias = signingEnv.getValue("RELEASE_KEY_ALIAS")
                keyPassword = signingEnv.getValue("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // 去掉 Material / AndroidX 里用不到的代码和资源，安装包约 2 MB
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // 高德原生库约 20 MB，默认不压缩（安装时直接映射）；压缩后安装包小一半多，代价是安装时解压一次
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// SignatureDocsTest 会核对 README 里的地图版本表，README 改了测试必须重跑
tasks.withType<Test>().configureEach {
    inputs.files(rootProject.file("README.md"), rootProject.file("README.en.md"))
        .withPropertyName("readmeFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    // 框架在运行时提供 API，只参与编译
    compileOnly(libs.libxposed.api)
    // 设置页读写 Remote Preferences；库是纯 Java，排除用不到的 Kotlin 标准库
    implementation(libs.libxposed.service) {
        exclude(group = "org.jetbrains.kotlin")
    }
    implementation(libs.material)
    // 轨迹页的地图（高德 3D 地图 SDK，含原生库）
    implementation(libs.amap.map3d)
    // 活动识别（步行、跑步、骑行、乘车）：由 Google Play 服务提供，没有 Google Play 服务的手机上不启用
    implementation(libs.play.services.location)
    testImplementation(libs.junit)
}
