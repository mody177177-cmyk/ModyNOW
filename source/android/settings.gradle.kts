pluginManagement {
    repositories {
        maven { url = uri(System.getProperty("modynow.localMaven") ?: "/home/hatch/workspace/tools/local-maven") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri(System.getProperty("modynow.localMaven") ?: "/home/hatch/workspace/tools/local-maven") }
        google()
        mavenCentral()
    }
}

rootProject.name = "OpenNOWAndroid"
include(":app")
