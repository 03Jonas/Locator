import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// 天地图 Key 从 local.properties 读取（该文件已 gitignore，不进版本库）
// 没配也能构建，此时地图自动降级到 OSM 调试底图
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val tiandituKey: String = localProps.getProperty("tianditu.key").orEmpty().trim()

/**
 * release 签名。
 *
 * 凭据只放 local.properties（已 gitignore），keystore 本身也在 app/keystore/ 且被忽略。
 * 缺配置时不阻断 debug 构建，只在打 release 时给出警告并产出未签名包。
 */
val releaseStorePath: String = localProps.getProperty("release.storeFile").orEmpty().trim()
val releaseStoreFile: File? =
    releaseStorePath.takeIf { it.isNotEmpty() }?.let { rootProject.file(it) }
val hasReleaseSigning: Boolean = releaseStoreFile?.exists() == true

/** release 包连的授权服务地址，上线前在 local.properties 改 server.releaseUrl */
val releaseLicenseUrl: String =
    localProps.getProperty("server.releaseUrl").orEmpty().trim()
        .ifEmpty { "https://license.your-domain.com/v1" }

/**
 * debug 是否跳过计次。
 * 日常调定位链路时设 true（默认），要验收付费流程时在 local.properties 写 skipLicense=false。
 */
val skipLicenseInDebug: Boolean =
    localProps.getProperty("skipLicense").orEmpty().trim().lowercase() != "false"

/**
 * 联调服务端地址。手机必须能直接访问到，所以不能用 127.0.0.1
 * （除非同时跑着 adb reverse，而 adb server 一重启隧道就没了）。
 *
 * 取值优先级：
 *   1. local.properties 的 server.host —— 多网卡、自动探测挑错时手动指定
 *   2. 自动探测本机局域网 IPv4 —— 优先 192.168.x，其次 10.x
 *   3. 127.0.0.1 —— 兜底（配合 adb reverse 仍可用）
 */
val localServerHost: String = run {
    localProps.getProperty("server.host")?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
    try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            // 跳过容器/虚拟网卡，否则容易挑到 docker0 这类手机访问不到的地址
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

android {
    namespace = "com.locator.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.locator.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 18
        versionName = "0.7.3"

        vectorDrawables { useSupportLibrary = true }

        // MapLibre 的 native 库体积大：只保留真机用得到的两个 ABI，砍掉 x86/x86_64
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }

        // 天地图 Key，由 MapLibreView 在加载 style 时注入
        buildConfigField("String", "TIANDITU_KEY", "\"$tiandituKey\"")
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
            // 真机联调直接连开发机的局域网 IP。
            // 不要再用 adb reverse：adb server 一旦重启（拔插线、换端口、后台被杀）隧道就没了，
            // 表现是搜索全失败、卡密报连不上，很难当场看出原因。
            // 优先级：local.properties 的 server.host → 自动探测本机局域网 IPv4 → 127.0.0.1
            buildConfigField("String", "LICENSE_BASE_URL", "\"http://$localServerHost:8787/v1\"")
            // 调试期默认跳过计次，方便反复验证定位链路；要测付费流程时在 local.properties 设 skipLicense=false
            buildConfigField("boolean", "SKIP_LICENSE", "$skipLicenseInDebug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                logger.warn(
                    "[Locator] 未配置 release 签名，产物将不可安装。" +
                        "请在 local.properties 填 release.storeFile / release.storePassword / release.keyAlias / release.keyPassword"
                )
            }
            buildConfigField("String", "LICENSE_BASE_URL", "\"$releaseLicenseUrl\"")
            buildConfigField("boolean", "SKIP_LICENSE", "false")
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
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.maplibre)

    // 沙盒内核（BlackBox / VirtualApp 血统）。宿主 = 本 App，进程内接管 AMS/PMS。
    // 注意：Bcore 的 Manifest 会合并 300+ Stub 组件，签名/包名变更后需真机回归。
    implementation(project(":Bcore"))

    debugImplementation(libs.androidx.compose.ui.tooling)
}
