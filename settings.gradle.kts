pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // BlackReflection（Bcore 的反射桥接）只发布在 jitpack
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "Locator"
include(":app")
// 授权后台 App：与面向用户的定位 App 分开打包，收银台能力不混进客户端
include(":admin")

// 沙盒内核：NewBlackbox（BlackBox 社区维护分支，适配到 Android 15+）
// 结构变化：black-fake / black-hook / pine / android-mirror 已合并进 Bcore，
// 镜像类改由 black-reflection + compiler 在编译期生成。
include(":Bcore")
include(":black-reflection")
include(":compiler")
