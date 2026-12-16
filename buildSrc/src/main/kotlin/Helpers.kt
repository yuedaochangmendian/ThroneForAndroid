import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.GradleException
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByName
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Base64
import java.util.Properties

private val Project.android get() = extensions.getByName<ApplicationExtension>("android")

/** Read on every call: buildSrc statics live as long as the Gradle daemon, so a cache would keep old versions. */
fun Project.requireMetadata(): Properties = Properties().apply {
    rootProject.file("nb4a.properties").inputStream().use { load(it) }
}

/** A `-P<property>` Gradle property, else the [env] variable (CI), else null. */
private fun Project.buildOption(property: String, env: String): String? =
    (findProperty(property) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() }

/** `stable` (default) or `preview`: `-Pthrone.channel` / `THRONE_CHANNEL`. */
fun Project.buildChannel(): String {
    val channel = buildOption("throne.channel", "THRONE_CHANNEL") ?: "stable"
    if (channel != "stable" && channel != "preview") throw GradleException("throne.channel must be stable or preview, got $channel")
    return channel
}

/**
 * The build part of versionCode (`VERSION_CODE * 1000 + build`): 999 for a stable tag build, the commit count since
 * the last stable tag for a preview, 0 for a local build (`-Pthrone.build` / `THRONE_BUILD`).
 */
fun Project.buildNumber(): Int {
    val raw = buildOption("throne.build", "THRONE_BUILD") ?: return 0
    val channel = buildChannel()
    val max = if (channel == "preview") 998 else 999
    return raw.toIntOrNull()?.takeIf { it in 0..max }
        ?: throw GradleException("throne.build must be 0..$max for $channel builds, got $raw")
}

/** SHA-256 of the release signing certificate pinned by the in-app updater, "" = no pin (`UPDATE_SIGNER_SHA256`). */
fun Project.updateSignerPin(): String {
    val raw = buildOption("throne.updateSignerSha256", "UPDATE_SIGNER_SHA256") ?: return ""
    val hex = raw.replace(":", "").lowercase()
    if (!hex.matches(Regex("[0-9a-f]{64}"))) throw GradleException("UPDATE_SIGNER_SHA256 is not a SHA-256 hex digest")
    return hex
}

fun Project.setupCommon() {
    android.apply {
        buildToolsVersion = "37.0.0"
        compileSdk = 37
        defaultConfig {
            minSdk = 33
            targetSdk = 37
        }
        buildTypes {
            getByName("release") {
                isMinifyEnabled = true
            }
        }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
        lint {
            showAll = true
            checkAllWarnings = true
            checkReleaseBuilds = true
            warningsAsErrors = true
            textOutput = project.file("build/lint.txt")
            htmlOutput = project.file("build/lint.html")
        }
        packaging {
            resources.excludes.addAll(
                listOf(
                    "**/*.kotlin_*",
                    "/META-INF/*.version",
                    "/META-INF/native/**",
                    "/META-INF/native-image/**",
                    "/META-INF/INDEX.LIST",
                    "DebugProbesKt.bin",
                    "com/**",
                    "org/**",
                    "**/*.java",
                    "**/*.proto",
                    "okhttp3/**"
                )
            )
        }
        buildTypes {
            getByName("release") {
                isShrinkResources = true
                if (System.getenv("nkmr_minify") == "0") {
                    isShrinkResources = false
                    isMinifyEnabled = false
                }
            }
            getByName("debug") {
                applicationIdSuffix = "debug"
                isDebuggable = true
                isJniDebuggable = true
            }
        }
    }
}

/**
 * Release signing from the environment (CI secrets): SIGNING_KEYSTORE_B64 (base64 keystore), SIGNING_STORE_PASSWORD,
 * SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD (defaults to the store password). Without them release builds stay unsigned;
 * debug builds always use the SDK debug key.
 */
fun Project.setupAppCommon() {
    setupCommon()

    val keystoreB64 = System.getenv("SIGNING_KEYSTORE_B64")?.trim()
    if (keystoreB64.isNullOrEmpty()) return
    fun requireEnv(name: String) = System.getenv(name)?.takeIf { it.isNotEmpty() }
        ?: throw GradleException("SIGNING_KEYSTORE_B64 is set but $name is missing")
    val storePass = requireEnv("SIGNING_STORE_PASSWORD")
    val alias = requireEnv("SIGNING_KEY_ALIAS")
    val keyPass = System.getenv("SIGNING_KEY_PASSWORD")?.takeIf { it.isNotEmpty() } ?: storePass
    val keystore = layout.buildDirectory.file("signing/release.keystore").get().asFile
    keystore.parentFile.mkdirs()
    keystore.writeBytes(Base64.getMimeDecoder().decode(keystoreB64))

    android.apply {
        val release = signingConfigs.create("release").apply {
            storeFile = keystore
            storePassword = storePass
            keyAlias = alias
            keyPassword = keyPass
        }
        buildTypes.getByName("release").signingConfig = release
    }
}

fun Project.setupApp() {
    val metadata = requireMetadata()
    val pkgName = metadata.getProperty("PACKAGE_NAME")
    val baseVersion = metadata.getProperty("VERSION_NAME")
    val versionIndex = metadata.getProperty("VERSION_CODE").toInt()
    val coreRef = metadata.getProperty("THRONE_CORE_REF")
    val preview = buildChannel() == "preview"
    val build = buildNumber()
    android.apply {
        defaultConfig {
            applicationId = pkgName
            // build is 0..999 (999 for a stable tag build, below it for previews), so 1000 builds per VERSION_CODE.
            versionCode = versionIndex * 1000 + build
            // Preview builds always carry one unique -pre.<build> suffix; a -pre.* already in baseVersion is replaced.
            val previewBase = baseVersion.substringBefore("-pre.")
            versionName = if (preview) "$previewBase-pre.$build" else baseVersion
            buildConfigField("String", "THRONE_CORE_REF", "\"$coreRef\"")
            buildConfigField("boolean", "PREVIEW", preview.toString())
            buildConfigField("String", "UPDATE_SIGNER_SHA256", "\"${updateSignerPin()}\"")
        }
    }
    setupAppCommon()

    android.apply {
        buildTypes {
            getByName("release") {
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    file("proguard-rules.pro")
                )
            }
        }

        // ThroneCore is built for android/arm64, android/arm and android/amd64 only.
        splits.abi {
            reset()
            isEnable = true
            isUniversalApk = false
            include("arm64-v8a")
            if (buildOption("throne.verifyAbi", "THRONE_VERIFY_ABI") == "x86_64") include("x86_64")
        }

        flavorDimensions += "vendor"
        productFlavors {
            create("oss") {
                buildConfigField("boolean", "IN_APP_UPDATER", "true")
            }
        }

    }

    // Throne-COUI-<versionName>-<abi>.apk per split output (the AGP 9 variant API).
    extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
        val versionName = variant.outputs.first().versionName.get()
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }?.identifier
            val suffix = if (abi != null) "-$abi" else ""
            val buildType = if (variant.buildType == "debug") "-debug" else ""
            output.outputFileName.set("Throne-COUI-$versionName$suffix$buildType.apk")
        }
    }
}