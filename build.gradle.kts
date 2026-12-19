// Timeline Plus 根构建脚本：插件版本和版本号规则。模块本身的配置在 xposed/build.gradle.kts。
plugins {
    alias(libs.plugins.android.application) apply false
}

// versionName：在 CI 上为发布 tag 构建时用 tag 名（如 v1.0），否则用 gradle.properties 里的 timelineplus.version。
// versionCode：提交数，每次发布都会递增。
val releaseTag = providers.environmentVariable("GITHUB_REF_TYPE").orNull
    ?.takeIf { it == "tag" }
    ?.let { providers.environmentVariable("GITHUB_REF_NAME").orNull }
    ?.takeIf { Regex("""v\d+(\.\d+)*""").matches(it) }

extra["appVersionName"] = releaseTag ?: ("v" + providers.gradleProperty("timelineplus.version").get())
extra["appVersionCode"] = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.get().trim().toInt()

// 依赖版本锁定在 xposed/gradle.lockfile，校验和在 gradle/verification-metadata.xml
subprojects {
    dependencyLocking { lockAllConfigurations() }
}
