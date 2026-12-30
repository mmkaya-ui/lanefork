// Changed for Lanefork in 2026, see NOTICE.
import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlinCompose)
    // To generate a BOM in CycloneDX format:
    // ./gradlew cyclonedxBom
    // id("org.cyclonedx.bom") version "3.2.4"
}

// two editions of the same app, neither with Google services, billing or crash reporting:
// fdroidFull, the whole one, and playFull for Google Play, whose rules keep apps that use Android's
// VPN from touching the ads of others. That one has no lists and no DNS servers against ads.
val taskNames = gradle.startParameter.taskNames.joinToString(",").lowercase()
val bundleBuild = taskNames.contains("bundle")

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()

val abiVersionCodes = mapOf(
    "armeabi-v7a" to 2,
    "arm64-v8a" to 3,
    "x86" to 8,
    "x86_64" to 9
)

// not from git, so that everyone who builds the same source gets the same app
val ownVersionName = providers.gradleProperty("VERSION_NAME").get()

fun getVersionCode(): Int {
    val envVersionCode = System.getenv("VERSION_CODE")
    if (envVersionCode == null) {
        logger.info("missing env version code")
    }
    val versionCodeValue = envVersionCode
        ?: project.providers.gradleProperty("VERSION_CODE").orNull
        ?: throw GradleException(
            "VERSION_CODE is missing. Set it in the environment or as a Gradle property; it must be a positive integer."
        )

    return versionCodeValue.toIntOrNull()?.takeIf { it > 0 }
        ?: throw GradleException(
            "Invalid VERSION_CODE '$versionCodeValue': expected a positive integer greater than zero."
        )
}

val appVersionCode = getVersionCode()
logger.info("version code: $appVersionCode")

try {
    if (keystorePropertiesFile.exists()) {
        keystoreProperties.load(FileInputStream(keystorePropertiesFile))
    }
} catch (ex: Exception) {
    logger.info("missing keystore prop: ${ex.message}")
}

// ref: developer.android.com/build/jdks#target-compat
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

// the leak test runs on a virtual phone, which needs the engine for a computer's processor, see leaktest/README.md
val leakTestEngine = providers.gradleProperty("leakTestEngine").orNull

android {
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    // https://developer.android.com/studio/build/configure-app-module
    namespace = "com.celzero.bravedns"

    defaultConfig {
        // its own id, so that it installs next to the original app; the code keeps the package names of Rethink
        applicationId = "mmkaya.app.multivpn"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // the engine is built for this one only; a library brings files for others, and Play would offer the app there
        if (bundleBuild) ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // do not include sdk dependency information in apks and bundle
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        create("config") {
            keyAlias = keystoreProperties.getProperty("keyAlias", "")
            keyPassword = keystoreProperties.getProperty("keyPassword", "")
            storeFile =
                keystoreProperties.getProperty("storeFile")?.let { file(it) } ?: file("/dev/null")
            storePassword = keystoreProperties.getProperty("storePassword", "")
            enableV1Signing = true // required for minSdk 23 (Android 6.0) on full
            enableV2Signing = true // Android 7.0–8.1
            enableV3Signing = true // Android 9.0+ (supports v3 verification & key rotation)
        }
    }

    if (leakTestEngine != null) sourceSets.getByName("androidTest") { kotlin.directories.apply { clear(); add("../leaktest/phone") }; java.directories.apply { clear() } }

    splits {
        abi {
            isEnable = !bundleBuild
            reset()
            include(if (leakTestEngine == null) "arm64-v8a" else "x86_64")
            isUniversalApk = false
        }
    }

    bundle {
        language {
            // Keep all locales in the base APK for in-app language switching
            enableSplit = false
        }
    }

    buildTypes {
        release {
            // a note about the git checkout, which differs from one computer to the next
            vcsInfo.include = false
            // AGP 9.3 DSL: enables both code and resource optimization and
            // includes the default Android keep rules (equivalent to
            // proguard-android-optimize.txt, which the webview removal in #352
            // allowed flipping back on). Project keep rules live in
            // src/main/keepRules/*.keep (see developer.android.com/topic/
            // performance/app-optimization/enable-app-optimization).
            optimization {
                enable = true // Enables code and resource optimizations.
            }
            ndk {
                // Use SYMBOL_TABLE to reduce symbol file size significantly
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            // build unsigned when signing keys are unavailable
            if (keystorePropertiesFile.exists() && !keystoreProperties.getProperty("storeFile").isNullOrEmpty()) {
                signingConfig = signingConfigs.getByName("config")
            }
        }
        register("leakCanary") {
            matchingFallbacks += listOf("debug")
            initWith(getByName("debug"))
        }
        register("releaseDebug") {
            initWith(getByName("release"))
            // set explicitly; initWith may not copy the optimization block
            optimization {
                enable = true // Enables code and resource optimizations (AGP 9.3 DSL).
            }
            signingConfig = signingConfigs.getByName("debug")
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        viewBinding = true
        resValues = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    packaging {
        // required for Google Play developer api model classes
        resources {
            excludes.add("META-INF/INDEX.LIST")
        }
    }

    flavorDimensions += listOf("releaseChannel", "releaseType")
    productFlavors {
        create("fdroid") {
            dimension = "releaseChannel"
            buildConfigField("boolean", "AD_BLOCKING", "true")
            buildConfigField("boolean", "WIFI_NAMES", "true")
            buildConfigField("boolean", "VPN_NOTICE", "false")
            buildConfigField("boolean", "UPDATE_NOTICE", "true")
        }
        create("play") {
            dimension = "releaseChannel"
            // its own id: Google Play must never "update" the whole app to this edition
            applicationId = "mmkaya.app.lanefork"
            // Google Play's automatic protection takes nothing older than Android 7; the whole app still runs on 6
            minSdk = 24
            buildConfigField("boolean", "AD_BLOCKING", "false")
            // rules by the name of a Wi-Fi need the location in the background, which Google Play hardly allows
            buildConfigField("boolean", "WIFI_NAMES", "false")
            // Google Play wants people to agree before the VPN passes on what they open
            buildConfigField("boolean", "VPN_NOTICE", "true")
            // Google Play updates its own edition
            buildConfigField("boolean", "UPDATE_NOTICE", "false")
        }
        create("full") {
            dimension = "releaseType"
            // getPackageInfo().versionCode not returning the correct value (in prod builds) when
            // value is set in AndroidManifest.xml so setting it here
            // for build type alpha, versionCode is set in env overriding gradle.properties
            versionCode = appVersionCode
            versionName = ownVersionName
            buildConfigField("int", "BASE_VERSION_CODE", appVersionCode.toString())
            vectorDrawables.useSupportLibrary = true
        }
    }
    sourceSets {
        getByName("main").res.directories.add("src/full/res")
        getByName("full").res.directories.clear()
    }
    lint {
        abortOnError = true
        ignoreTestSources = true
        disable.addAll(
            listOf(
                "FragmentLiveDataObserve",
                "FragmentBackPressedCallback", "FragmentAddMenuProvider"
            )
        )
    }

}

kotlin {
    compilerOptions {
        languageVersion.set(
            KotlinVersion.fromVersion(libs.versions.kotlin.get().substringBeforeLast("."))
        )
        freeCompilerArgs.addAll(
            "-Xwarning-level=SENSELESS_COMPARISON:disabled",
            // centralized M3 opt-in for the TV Compose UI
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

// Robolectric-heavy tests (ConnectionMonitorTest, FirewallManagerTest, fuzz tests) exhaust
// the default 512MB test-worker heap with OutOfMemoryError; org.gradle.jvmargs does not
// apply to test workers, so raise the per-test-JVM heap explicitly.
tasks.withType<Test>().configureEach {
    maxHeapSize = "3g"
    jvmArgs("-XX:MaxMetaspaceSize=1g")
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.outputs.forEach { output ->
            val abi =
                output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            if (abi != null) {
                // ABI-specific output: assign the correct per-ABI version code
                // e.g. for arm64-v8a: 3 * 10000000 + versionCode
                val multiplier = abiVersionCodes[abi] ?: 0
                val v = multiplier * 10000000 + (output.versionCode.get())
                output.versionCode.set(v)
            } else {
                // universal APK: preserve existing production behaviour (arm64-v8a multiplier)
                // so installed universal APKs are not treated as a downgrade
                // when splits are disabled (e.g. alpha builds), firstAbi is null; fall back to
                // the arm64-v8a multiplier (3) so versionCode arithmetic still works
                val multiplier = abiVersionCodes.getValue("arm64-v8a")
                val v = multiplier * 10000000 + (output.versionCode.get())
                output.versionCode.set(v)
            }
        }
    }
}

dependencies {

    implementation(libs.googleGuavaGuava)

    // https://developer.android.com/studio/write/java8-support
    // included to fix issues with Android 6 support, issue#563
    coreLibraryDesugaring(libs.androidToolsDesugarJdkLibs)

    "fullImplementation"(libs.jetbrainsKotlinKotlinStdlibJdk8)
    "fullImplementation"(libs.androidxAppcompatAppcompat)
    "fullImplementation"(libs.androidxCoreCoreKtx)
    implementation(libs.androidxPreferencePreferenceKtx)
    "fullImplementation"(libs.androidxConstraintlayoutConstraintlayout)
    "fullImplementation"(libs.androidxSwiperefreshlayoutSwiperefreshlayout)

    "fullImplementation"(libs.jetbrainsKotlinxKotlinxCoroutinesCore)
    "fullImplementation"(libs.jetbrainsKotlinxKotlinxCoroutinesAndroid)

    // LiveData
    implementation(libs.androidxLifecycleLifecycleLivedataKtx)
    implementation(libs.googleCodeGsonGson)

    implementation(libs.androidxRoomRoomRuntime)
    ksp(libs.androidxRoomRoomCompiler)
    implementation(libs.androidxRoomRoomKtx)
    implementation(libs.androidxRoomRoomPaging)

    "fullImplementation"(libs.androidxLifecycleLifecycleViewmodelKtx)
    "fullImplementation"(libs.androidxLifecycleLifecycleRuntimeKtx)

    // Pagers Views
    implementation(libs.androidxPagingPagingRuntimeKtx)
    "fullImplementation"(libs.androidxFragmentFragmentKtx)
    implementation(libs.googleAndroidMaterialMaterial)
    "fullImplementation"(libs.androidxViewpager2Viewpager2)

    "fullImplementation"(libs.squareupOkhttp3Okhttp)
    "fullImplementation"(libs.squareupOkhttp3OkhttpDnsoverhttps)

    "fullImplementation"(libs.squareupRetrofit2Retrofit)
    "fullImplementation"(libs.squareupRetrofit2ConverterGson)

    implementation(libs.squareupOkioOkioJvm)
    // Glide
    "fullImplementation"(libs.githubBumptechGlideGlide) {
        exclude(group = "glide-parent")
    }
    "fullImplementation"(libs.githubBumptechGlideOkhttp3Integration) {
        exclude(group = "glide-parent")
    }

    // Ref: https://stackoverflow.com/a/46638213
    "kspFull"(libs.githubBumptechGlideCompiler)
    // Swipe button animation
    "fullImplementation"(libs.facebookShimmerShimmer)

    // Koin core
    implementation(libs.insertKoinKoinCore)
    // Koin main (Scope, ViewModel ...)
    implementation(libs.insertKoinKoinAndroid)

    implementation(libs.huAutsoftKrate)

    // the network engine, built by engine/build.sh from Firestack's source with engine/*.patch
    implementation(files(leakTestEngine ?: "../engine/firestack.aar"))

    // Work manager
    implementation(libs.androidxWorkWorkRuntimeKtx) {
        modules {
            module("com.google.guava:listenablefuture") {
                replacedBy("com.google.guava:guava", "listenablefuture is part of guava")
            }
        }
    }

    // for handling IP addresses and subnets, both IPv4 and IPv6
    // seancfoley.github.io/IPAddress/ipaddress.html
    implementation(libs.githubSeancfoleyIpaddress)

    testImplementation(libs.junitJunit)
    testImplementation(libs.androidxWorkWorkTesting)
    androidTestImplementation(libs.androidxTestExtJunit)
    androidTestImplementation(libs.androidxTestEspressoEspressoCore)
    androidTestImplementation(libs.androidxTestEspressoEspressoAccessibility)
    androidTestImplementation(libs.androidxTestRules)
    testImplementation(libs.robolectricRobolectric)
    testImplementation(libs.androidxTestCore)
    testImplementation(libs.androidxTestExtJunit)
    testImplementation(libs.mockitoMockitoCore)
    // Added test dependencies for comprehensive testing
    testImplementation(libs.mockkMockk)
    testImplementation(libs.mockkMockkAndroid)
    testImplementation(libs.androidxArchCoreCoreTesting)
    testImplementation(libs.jetbrainsKotlinxKotlinxCoroutinesTest)
    testImplementation(libs.insertKoinKoinTest)
    testImplementation(libs.insertKoinKoinTestJunit4)
    androidTestImplementation(libs.insertKoinKoinTest)
    androidTestImplementation(libs.insertKoinKoinTestJunit4)
    androidTestImplementation(libs.mockkMockkAndroid)

    "leakCanaryImplementation"(libs.squareupLeakcanaryLeakcanaryAndroid)

    "fullImplementation"(libs.androidxNavigationNavigationFragmentKtx)
    "fullImplementation"(libs.androidxNavigationNavigationUiKtx)

    "fullImplementation"(libs.androidxBiometricBiometric)


    // for encrypting wireguard configuration files
    implementation(libs.androidxSecuritySecurityAppAuthenticator)
    androidTestImplementation(libs.androidxSecuritySecurityAppAuthenticator)

    // barcode scanner for wireguard
    "fullImplementation"(libs.journeyappsZxingAndroidEmbedded)

    // for confetti animation
    "fullImplementation"(libs.nlDionsegijnKonfettiCompose)


    implementation(platform(libs.androidxComposeComposeBom))
    implementation(libs.androidxComposeRuntimeRuntime)
    implementation(libs.androidxComposeUiUi)
    implementation(libs.androidxComposeUiUiToolingPreview)
    implementation(libs.androidxComposeFoundationFoundation)
    implementation(libs.androidxComposeRuntimeRuntimeLivedata)
    implementation(libs.androidxComposeMaterial3Material3)
    implementation(libs.androidxActivityActivityCompose)
    implementation(libs.androidxLifecycleLifecycleRuntimeCompose)
    implementation(libs.androidxLifecycleLifecycleViewmodelCompose)
    implementation(libs.androidxComposeMaterialMaterialIconsExtended)
    implementation(libs.androidxPagingPagingCompose)

    constraints {
        implementation(libs.androidxAnnotationAnnotationExperimental)
    }

    implementation(libs.androidxFragmentFragmentCompose)
    testImplementation(libs.androidxComposeUiTestJunit4)
    testImplementation(libs.androidxTestEspressoEspressoCore)
    androidTestImplementation(platform(libs.androidxComposeComposeBom))
    androidTestImplementation(libs.androidxComposeUiTestJunit4)
    debugImplementation(libs.androidxComposeUiTestManifest)

    lintChecks(libs.androidSecurityLintLint)

    // battery optimization permission helper
    implementation(libs.waseemsabirBetterypermissionhelper)

}
