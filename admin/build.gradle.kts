import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// 默认服务器地址：优先 local.properties 的 server.host，否则自动探测局域网 IP
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val localServerHost: String = run {
    localProps.getProperty("server.host")?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
    try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .filterNot {
                val n = it.name.lowercase()
                n.startsWith("docker") || n.startsWith("veth") || n.startsWith("vethernet")
            }
            .flatMap { n -> n.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .sortedBy { ip ->
                when {
                    ip.startsWith("192.168.") -> 0
                    ip.startsWith("10.") -> 1
                    else -> 2
                }
            }
            .firstOrNull() ?: "127.0.0.1"
    } catch (e: Exception) {
        "127.0.0.1"
    }
}

/**
 * release 签名：复用主 App 的 keystore，凭据同样只放 local.properties（已 gitignore）。
 * 缺配置时不阻断 debug 构建，只在打 release 时告警并产出未签名包。
 */
val releaseStorePath: String = localProps.getProperty("release.storeFile").orEmpty().trim()
val releaseStoreFile: File? =
    releaseStorePath.takeIf { it.isNotEmpty() }?.let { rootProject.file(it) }
val hasReleaseSigning: Boolean = releaseStoreFile?.exists() == true

android {
    namespace = "com.locator.admin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.locator.admin"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.1.6"

        vectorDrawables { useSupportLibrary = true }

        // 首次启动预填的服务器地址（登录页可改）：优先 local.properties 的 server.releaseUrl
        val defaultBase = localProps.getProperty("server.releaseUrl").orEmpty().trim().ifEmpty { "https://license.example.com:8443" }
        buildConfigField("String", "DEFAULT_BASE_URL", "\"$defaultBase\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath)
                storePassword = localProps.getProperty("release.storePassword").orEmpty().trim()
                keyAlias = localProps.getProperty("release.keyAlias").orEmpty().trim()
                keyPassword = localProps.getProperty("release.keyPassword").orEmpty().trim()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                logger.warn("[Locator-Admin] 未配置 release 签名，产物将不可安装")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
