plugins {
    id("com.android.application")
}

android {
    namespace = "dev.pixelmotion"
    // Compile against API 35 stubs; runtime hooks target Android 17 / API 37.
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.pixelmotion.a10.recents"
        minSdk = 37
        targetSdk = 37
        versionCode = providers.gradleProperty("versionCode").orElse("1000").get().toInt()
        versionName = providers.gradleProperty("versionName").orElse("0.1.0-dev").get()
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("RELEASE_STORE_FILE") ?: "release-keystore.jks")
            storePassword = System.getenv("RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    sourceSets {
        getByName("main") {
            java.setSrcDirs(listOf(
                "src/main/java",
                fileTree("../pixel-suite/src") {
                    include(
                        "dev/pixelmotion/a11/motion/**/*.java",
                        "dev/pixelsuite/splash/**/*.java",
                        "dev/pixelsuite/clock/**/*.java",
                    )
                }
            ))
            res.srcDirs("src/main/res")
            assets.srcDirs("src/main/assets")
        }
    }
}

dependencies {
    // Compile against Xposed signatures, but never package the stub classes in the APK.
    compileOnly(project(":xposed-stubs"))
}
