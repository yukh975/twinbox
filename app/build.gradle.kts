import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val fdroidBuild = providers.gradleProperty("fdroidBuild").map(String::toBoolean).getOrElse(false)
val playBuild = providers.gradleProperty("playBuild").map(String::toBooleanStrict).getOrElse(false)
require(!playBuild || !fdroidBuild) { "Choose either Google Play or F-Droid." }
val selfUpdate = !fdroidBuild && !playBuild

android {
    namespace = "net.yukh.twinbox"
    compileSdk = if (playBuild) 36 else 35
    if (playBuild) {
        buildToolsVersion = "35.0.0"
        // The in-app language picker must work independently of device locales.
        bundle.language.enableSplit = false
        sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    }
    if (fdroidBuild) {
        buildToolsVersion = "35.0.0"
        sourceSets.getByName("release").manifest.srcFile("src/fdroid/AndroidManifest.xml")
    }

    defaultConfig {
        buildConfigField("boolean", "SELF_UPDATE", selfUpdate.toString())
        buildConfigField("boolean", "GOOGLE_PLAY", playBuild.toString())
        applicationId = "net.yukh.twinbox"
        minSdk = 26
        targetSdk = if (playBuild) 36 else 35
        // Play 26.12.16.121 used 351796345. Increment independently of calendar rollovers.
        // For Play, reserve each new number in build-number.txt before running CI.
        val datePart = (project.findProperty("appBuildDate") as String?) ?: todayYyMmDd()
        val explicit = (project.findProperty("appBuildNumber") as String?)?.toIntOrNull()
        val buildNumber = explicit ?: readBuildNumber()
        versionName = "$datePart.$buildNumber"
        require(selfUpdate || (project.hasProperty("appBuildDate") && explicit != null)) {
            "Store builds require appBuildDate and appBuildNumber."
        }
        val vCode = datePart.split('.').let { (y, m, d) -> y.toInt() * 10000 + m.toInt() * 100 + d.toInt() } * 100_000L + buildNumber
        versionCode = if (playBuild) {
            require(buildNumber in 121..1_748_203_776)
            351_796_224 + buildNumber
        } else vCode.toInt()

        // для сравнения версий в приложении (long не зависит от знака 32-битного поля)
        buildConfigField("long", "APP_VERSION_CODE", "${vCode}L")
        buildConfigField("String", "APP_VERSION_NAME", "\"$versionName\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        fun updateProperty(name: String) = if (selfUpdate) project.findProperty(name) ?: "" else ""
        buildConfigField("String", "APP_CHANNEL", "\"${updateProperty("appChannel")}\"")
        buildConfigField("String", "RELEASE_KEY_HEX", "\"${updateProperty("releaseKeyHex")}\"")
        buildConfigField("String", "EXPECTED_SIGNER_SHA256", "\"${updateProperty("expectedCertSha256")}\"")
    }

    // Подпись релиза — ТОЛЬКО боевым ключом. Ключ ищется так:
    //  1) TWINBOX_KEYSTORE_FILE / TWINBOX_KEYSTORE_PASSWORD / TWINBOX_KEY_ALIAS / TWINBOX_KEY_PASSWORD (env);
    //  2) ~/.android/twinbox-release.jks + пассфразы из env или из ~/.android/twinbox-keystore.properties;
    //  3) секреты из GitLab CI (ANDROID_KEYSTORE_B64 / ANDROID_KEY_ALIAS / …), если их положить в env;
    // без ключа задача release ПАДАЕТ (не подписываем debug-ключом — иначе обновление не встанет поверх).
    val homeKeystore = File(System.getProperty("user.home"), ".android/twinbox-release.jks")
    val propsFile = File(System.getProperty("user.home"), ".android/twinbox-keystore.properties")
    val props = Properties().apply { if (propsFile.exists()) propsFile.inputStream().use { load(it) } }
    fun secret(env: String, prop: String) = System.getenv(env) ?: props.getProperty(prop)
    val ksFile = System.getenv("TWINBOX_KEYSTORE_FILE")?.let { File(it) } ?: homeKeystore.takeIf { it.exists() }
    val ksPass = secret("TWINBOX_KEYSTORE_PASSWORD", "storePassword")
    val keyAliasName = secret("TWINBOX_KEY_ALIAS", "keyAlias") ?: "twinbox"
    val keyPass = secret("TWINBOX_KEY_PASSWORD", "keyPassword") ?: ksPass
    val hasReleaseKey = ksFile != null && ksFile.exists() && !ksPass.isNullOrBlank()

    signingConfigs {
        create("release") {
            if (hasReleaseKey) {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = keyAliasName
                keyPassword = keyPass
            }
        }
    }

    // Локальный debug-ключ не в ~/.android, если там нет прав записи (сборка в песочнице)
    if (System.getenv("ANDROID_DEBUG_KEYSTORE") != null) {
        signingConfigs.getByName("debug").storeFile =
            file(System.getenv("ANDROID_DEBUG_KEYSTORE") + "/debug.keystore")
    }

    // имя файла APK с версией (app/build/outputs/apk/debug/twinbox-<версия>.apk)
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "twinbox-${versionName}.apk"
        }
    }

    buildTypes {
        release {
            // дебаг в релиз не попадает: R8, без отладки, без лишних ресурсов
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!fdroidBuild) signingConfig = signingConfigs.getByName("release")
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
        resources.excludes += setOf(
            "META-INF/INDEX.LIST", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA",
            "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/**",
        )
    }
}

/** Непрерывный номер последней сборки; 0 — ещё не собирали. */
fun readBuildNumber(): Int {
    val f = File(rootProject.projectDir, "build-number.txt")
    // формат файла: "<номер>|<дата последнего релиза>"
    return runCatching { f.readText().trim().lineSequence().first().trim().substringBefore('|').toInt() }.getOrDefault(0)
}

/** Дата сборки в формате ГГ.ММ.ДД без лидирующих нулей (26.10.26). */
fun todayYyMmDd(): String =
    SimpleDateFormat("yy.M.d", Locale.US).format(Date())


/**
 * +1 после успешного assembleRelease (штатного, без явного -PappBuildNumber).
 */
/**
 * Увеличить номер релиза на 1. Запускать ПЕРЕД сборкой публикуемого релиза:
 *   ./gradlew bumpReleaseNumber && ./gradlew assembleRelease
 * Никакая сборка сама номер не меняет — поэтому пропусков в нумерации нет.
 */
tasks.register("bumpReleaseNumber") {
    doLast {
        val f = File(rootProject.projectDir, "build-number.txt")
        val last = readBuildNumber()
        val today = SimpleDateFormat("yy.M.d", Locale.US).format(Date())
        f.writeText("${last + 1}|$today\n")
        println("номер релиза → ${last + 1} (следующая сборка будет $today.${last + 1})")
    }
}

// Ключ подписи релизов и отпечаток сертификата — в UpdateConfig.kt (константы в APK).
// Задаются CI-переменными: TWINBOX_RELEASE_KEY_HEX (защищённая) и cert-sha256 из ключа.
val releaseKeyHex = (project.findProperty("releaseKeyHex") as String?) ?: System.getenv("TWINBOX_RELEASE_KEY_HEX").orEmpty()
val expectedCertSha256 = (project.findProperty("expectedCertSha256") as String?) ?: System.getenv("TWINBOX_CERT_SHA256").orEmpty()
val appChannel = (project.findProperty("appChannel") as String?) ?: System.getenv("TWINBOX_CHANNEL").orEmpty()

val stampUpdateConfig by tasks.registering {
    val src = file("src/main/java/net/yukh/twinbox/update/UpdateConfig.kt")
    inputs.property("key", releaseKeyHex)
    inputs.property("cert", expectedCertSha256)
    inputs.property("channel", appChannel)
    outputs.file(src)
    doLast {
        var text = src.readText()
        text = text.replace(Regex("""AEAD_KEY_HEX = "[0-9a-fA-F]*""""), """AEAD_KEY_HEX = "${releaseKeyHex.trim().lowercase()}"""")
        text = text.replace(Regex("""EXPECTED_SIGNER_SHA256 = "[0-9a-fA-F:]*""""), """EXPECTED_SIGNER_SHA256 = "${expectedCertSha256.trim().lowercase().replace(":", "")}"""")
        text = text.replace(Regex("""INSTALLED_CHANNEL = "[a-z]*""""), """INSTALLED_CHANNEL = "${appChannel.trim().lowercase()}"""")
        src.writeText(text)
    }
}
if (selfUpdate) tasks.named("preBuild") { dependsOn(stampUpdateConfig) }

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.ui)
    // The player is only initialized for legacy files. Play delivers the device ABI.
    implementation("org.videolan.android:libvlc-all:3.7.8") {
        exclude(group = "androidx.legacy", module = "legacy-support-v4")
        // The Android binding is Java. Keep the Kotlin runtime aligned with our compiler.
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }

    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.aomedia.avif.android:avif:1.3.0.841110fd")
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.jcifs.ng)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("commons-net:commons-net:3.13.0")
    implementation("com.github.mwiede:jsch:2.28.10")
    implementation(libs.slf4j.nop)
    implementation(libs.zxing.core)

    debugImplementation(libs.androidx.compose.ui.tooling)
    // Тест пульта ТВ: настоящие ключи через систему и проверка, где фокус
    // (gradle :app:connectedDebugAndroidTest на эмуляторе).
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.activity:activity-compose:1.9.3")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
