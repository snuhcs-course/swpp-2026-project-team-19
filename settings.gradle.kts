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
        if (providers.environmentVariable("GITHUB_ACTIONS").orNull == "true") {
            // Maven Central rate-limits this large Robolectric test JAR on hosted runners.
            exclusiveContent {
                forRepository {
                    maven {
                        name = "GoogleMavenCentralMirror"
                        url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                    }
                }
                filter {
                    includeVersion("org.robolectric", "nativeruntime-dist-compat", "1.0.19")
                }
            }
        }
        mavenCentral()
        // Official KakaoMaps SDK v2 Maven repository.
        maven { url = uri("https://devrepo.kakao.com/nexus/repository/kakaomap-releases/") }
    }
}

rootProject.name = "BottleMap"
include(":app")
project(":app").projectDir = file("android/app")
