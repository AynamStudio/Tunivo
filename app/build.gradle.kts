import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * Release signing credentials come from the environment (TUNIVO_STORE_FILE, TUNIVO_STORE_PASSWORD,
 * TUNIVO_KEY_ALIAS, TUNIVO_KEY_PASSWORD) or from an untracked keystore.properties in the project root
 * (storeFile, storePassword, keyAlias, keyPassword). Nothing secret is ever read from a tracked file.
 * See docs/RELEASE.md and keystore.properties.example.
 */
class ReleaseSigning(private val root: File) {
    private val fileProps = Properties().apply {
        val f = File(root, "keystore.properties")
        if (f.isFile) f.inputStream().use { load(it) }
    }
    private val envNames = mapOf(
        "storeFile" to "TUNIVO_STORE_FILE", "storePassword" to "TUNIVO_STORE_PASSWORD",
        "keyAlias" to "TUNIVO_KEY_ALIAS", "keyPassword" to "TUNIVO_KEY_PASSWORD",
    )
    val keys get() = envNames.keys
    fun envName(key: String) = envNames.getValue(key)
    fun value(key: String): String? =
        System.getenv(envNames.getValue(key))?.takeIf { it.isNotBlank() } ?: fileProps.getProperty(key)?.takeIf { it.isNotBlank() }
    val missing get() = keys.filter { value(it) == null }
    val complete get() = missing.isEmpty()
}

val releaseSigning = ReleaseSigning(rootProject.projectDir)

/**
 * Self-update configuration. Release builds always talk to the production site and trust only its two hosts;
 * the override below is applied to DEBUG builds only, so a mock server can never be reached from a release.
 */
val productionUpdateBase = "https://tunivo.aynam.in"
val productionUpdateHosts = "tunivo.aynam.in,downloads.tunivo.aynam.in"
val debugUpdateBase = (providers.gradleProperty("tunivo.updateBaseUrl").orNull ?: productionUpdateBase).trim().trimEnd('/')
val debugUpdateHost = Regex("^https?://([^/:]+)").find(debugUpdateBase)?.groupValues?.get(1).orEmpty()
val debugUpdateCleartext = debugUpdateBase.startsWith("http://")

/** SHA-256 of the official production signing certificate, supplied at build time. Never invented here. */
val officialCert = (System.getenv("TUNIVO_OFFICIAL_CERT_SHA256") ?: providers.gradleProperty("tunivo.officialCertSha256").orNull ?: "")
    .lowercase().filter { it in "0123456789abcdef" }

android {
    namespace = "com.tunivo.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tunivo.app"
        minSdk = 26
        targetSdk = 36
        // -Ptunivo.versionCode / -Ptunivo.versionName exist only to build a newer copy for testing the updater.
        versionCode = providers.gradleProperty("tunivo.versionCode").orNull?.toIntOrNull() ?: 3
        versionName = providers.gradleProperty("tunivo.versionName").orNull ?: "0.3.0"
        resourceConfigurations += listOf("en")
        val feedbackEmail = (System.getenv("TUNIVO_FEEDBACK_EMAIL") ?: providers.gradleProperty("tunivo.feedbackEmail").orNull ?: "").trim().filter { it.isLetterOrDigit() || it in "@._+-" }
        buildConfigField("String", "FEEDBACK_EMAIL", "\"$feedbackEmail\"")
        buildConfigField("String", "UPDATE_CHANNEL", "\"stable\"")
        buildConfigField("String", "OFFICIAL_CERT_SHA256", "\"$officialCert\"")
    }

    signingConfigs {
        if (releaseSigning.complete) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.value("storeFile")!!)
                storePassword = releaseSigning.value("storePassword")
                keyAlias = releaseSigning.value("keyAlias")
                keyPassword = releaseSigning.value("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigning.complete) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "UPDATE_BASE_URL", "\"$productionUpdateBase\"")
            buildConfigField("String", "UPDATE_TRUSTED_HOSTS", "\"$productionUpdateHosts\"")
            buildConfigField("boolean", "UPDATE_ALLOW_CLEARTEXT", "false")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "UPDATE_BASE_URL", "\"$debugUpdateBase\"")
            buildConfigField("String", "UPDATE_TRUSTED_HOSTS", "\"$productionUpdateHosts,$debugUpdateHost\"")
            buildConfigField("boolean", "UPDATE_ALLOW_CLEARTEXT", "$debugUpdateCleartext")
            // Debug builds may ask the backend for the stable, beta or internal release channel; release builds are always stable.
            val debugChannel = providers.gradleProperty("tunivo.updateChannel").orNull?.takeIf { it in listOf("stable", "beta", "internal") } ?: "stable"
            buildConfigField("String", "UPDATE_CHANNEL", "\"$debugChannel\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "DebugProbesKt.bin")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // Media3's UnstableApi is opted into explicitly with Kotlin @OptIn (compiler-enforced); the
        // Java-annotation lint check does not recognise Kotlin's @OptIn.
        disable += "UnsafeOptInUsageError"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)

    implementation(libs.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.palette)
    implementation(libs.zxing.core)
    implementation(libs.androidx.fragment)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)

    implementation(libs.work.runtime.ktx)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)
}

// A release package must never be produced with the wrong key, or with no key and no warning.
gradle.taskGraph.whenReady {
    val releaseTasks = setOf("assembleRelease", "bundleRelease", "packageRelease", "packageReleaseBundle", "signReleaseBundle")
    val building = allTasks.any { it.project == project && it.name in releaseTasks }
    val allowUnsigned = providers.gradleProperty("tunivo.allowUnsignedRelease").orNull == "true"
    if (building && !releaseSigning.complete && !allowUnsigned) {
        val names = releaseSigning.missing.joinToString("\n") { "  - $it (env ${releaseSigning.envName(it)} or keystore.properties)" }
        throw GradleException(
            "Release signing is not configured, so no release APK or bundle was built.\n" +
                "Missing:\n$names\n" +
                "Create your upload keystore and fill in keystore.properties (see keystore.properties.example and docs/RELEASE.md).\n" +
                "Debug builds are unaffected. To build an UNSIGNED release for a size or lint check only, pass -Ptunivo.allowUnsignedRelease=true.",
        )
    }
    if (building && releaseSigning.complete && !allowUnsigned) verifyOfficialSigningIdentity()
}

/** Public fingerprint of the throwaway certificate used for pipeline tests. It must never be the production identity. */
val knownTestCertSha256 = "57b5edda2cf3026f9fca2ef6941d01c27eeec429d4acf06c960e0808db0e2870"

/**
 * Production APKs must be signed with the one permanent production identity, and the app is built to recognise exactly
 * that identity (TUNIVO_OFFICIAL_CERT_SHA256). A build whose pin is missing, is the test certificate, or differs from
 * the key actually signing the APK would ship an app that rejects its own updates or can never leave a mandatory lock,
 * so such a build is refused. Only public fingerprints are compared and printed; no secret is ever logged.
 */
fun verifyOfficialSigningIdentity() {
    if (officialCert.length != 64) {
        throw GradleException(
            "TUNIVO_OFFICIAL_CERT_SHA256 (or -Ptunivo.officialCertSha256) is required for a signed release build: " +
                "the 64-hex-digit SHA-256 of the permanent production signing certificate. See docs/RELEASE.md.",
        )
    }
    if (officialCert == knownTestCertSha256) {
        throw GradleException("The configured official certificate fingerprint is the throwaway test certificate. Use the production fingerprint.")
    }
    val keystore = KeyStore.getInstance(rootProject.file(releaseSigning.value("storeFile")!!), releaseSigning.value("storePassword")!!.toCharArray())
    val cert = keystore.getCertificate(releaseSigning.value("keyAlias")!!)
        ?: throw GradleException("The configured key alias was not found in the keystore.")
    val actual = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
    if (actual != officialCert) {
        throw GradleException(
            "The signing key's certificate (SHA-256 $actual) does not match TUNIVO_OFFICIAL_CERT_SHA256 ($officialCert). " +
                "Building would produce an app that rejects its own updates. Fix the pin or the keystore.",
        )
    }
}

// Firebase Cloud Messaging needs the project's own google-services.json. Without it the app still builds and runs;
// push is simply inactive and updates are found by the launch, foreground and background checks.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
