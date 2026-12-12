// 国内镜像（阿里云）与官方源的取舍：
//
// 镜像只给**国内本地**用——GitHub Actions 的 runner 在美国，连阿里云又慢又不稳，
// 而镜像排在仓库列表第一位，一旦超时整个插件解析就失败。实测同一次改动里
// macOS 挂 KSP、Windows/Linux 挂 baselineprofile，各挂一个、位置不固定，
// 就是典型的网络抖动。CI 上直接跳过镜像，走下面的官方源。
//
// 判据用 `CI`（GitHub Actions / GitLab / 大多数 CI 都会设），不写死 GITHUB_ACTIONS，
// 换 CI 系统时不用回来改。
//
// 注意：`pluginManagement {}` 是 Gradle 从 settings 脚本里单独抽取处理的块，
// **拿不到脚本顶层的 val**，所以判据必须在块内现取，不能提到外面共用。

pluginManagement {
    repositories {
        val useCnMirrors = System.getenv("CI") != "true"
        if (useCnMirrors) {
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
            maven {
                url = uri("https://maven.aliyun.com/repository/google")
                content {
                    includeGroupByRegex("com\\.android.*")
                    includeGroupByRegex("com\\.google.*")
                    includeGroupByRegex("androidx.*")
                }
            }
            maven { url = uri("https://maven.aliyun.com/repository/central") }
        }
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
        val useCnMirrors = System.getenv("CI") != "true"
        if (useCnMirrors) {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/central") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "CyMusic"
include(":app")
include(":baselineprofile")
include(":shared")
include(":desktop")
