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
    testImplementation(libs.junit)
}
