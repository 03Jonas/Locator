plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.locator.hook"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.locator.hook"
        minSdk = 26
        // 模块自身降 targetSdk，避免带进 Android 12 的 hidden API 限制
        targetSdk = 30
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Xposed API 只参与编译，运行时由宿主框架提供
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    compileOnly(files("libs/xposed-api82.jar"))
}
