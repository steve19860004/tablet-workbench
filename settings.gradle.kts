pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "TabletWorkbench"
include(":app")

// 只給模擬平板測試用的影片播放 App
if (System.getenv("CI_PLAYER") == "1") {
    include(":player")
    project(":player").projectDir = file("ci/player")
}
