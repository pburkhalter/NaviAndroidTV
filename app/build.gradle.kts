import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version from git: versionCode = number of commits (grows with every commit, the same locally and in CI) plus
// [HISTORY], versionName = NAVI_VERSION (CI: the tag, e.g. 1.52) or 1.<count>.
// HISTORY: this repository started fresh on 2026-11-28; builds of the earlier history reached versionCode 378, and
// Android refuses to install a lower one over them.
val HISTORY = 1000
val commitCount: Int = try {
    providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }.standardOutput.asText.get().trim().toInt()
} catch (e: Exception) { 1 }
// Navi's build date (Einstellungen → System): the time of the commit it is built from, so a commit always builds the
// same APK (a clock here would change BuildConfig, and with it every build); 0 = not known (no git).
val commitTime: Long = try {
    providers.exec { commandLine("git", "log", "-1", "--format=%ct") }.standardOutput.asText.get().trim().toLong() * 1000
} catch (e: Exception) { 0L }

// The Google Play build (docs/release/play-store.md): `-Pnavi.play` builds the same app without what Play's policies
// forbid or question — the box shell (own adb key), the Menu-key accessibility service and the secure settings it
// keeps, the overlay, the HOME alias, power-on, and the plugins of unofficial or box-only APIs (src/play/kotlin's
// Catalog) — with the demo's way in on the wizard's first step. Without it nothing changes: the one sideload APK.
val play: Boolean = providers.gradleProperty("navi.play").map { it != "false" }.getOrElse(false)

// Play's upload key (docs/release/play-store.md → Upload key): keystore.properties (git-ignored, beside this repo's
// keystore.properties.example) or the environment (CI). Only a Play build uses it; the sideload build keeps the debug
// key and scripts/sign.sh.
val upload: Map<String, String> = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }.entries.associate { (k, v) -> k.toString() to v.toString().trim() }
} ?: listOf("storeFile", "storePassword", "keyAlias", "keyPassword").mapNotNull { k ->
    System.getenv("NAVI_UPLOAD_" + k.uppercase())?.let { k to it }
}.toMap()

android {
    namespace = "ch.pburkhalter.navitv"
    compileSdk = 36

    defaultConfig {
        applicationId = "ch.pburkhalter.navitv"
        minSdk = 29
        // 34 is also Play's floor for Android TV apps (docs/release/play-store.md → R2; phones need 36).
        targetSdk = 34
        // NAVI_VERSION_CODE: a second upload of the same commit to Play (every upload needs a new code).
        versionCode = System.getenv("NAVI_VERSION_CODE")?.toInt() ?: (HISTORY + commitCount)
        versionName = System.getenv("NAVI_VERSION")?.removePrefix("v") ?: "1.$commitCount"
        buildConfigField("boolean", "PLAY", play.toString())
        buildConfigField("long", "BUILD_TIME", "${commitTime}L")
        // Play wants the privacy policy linked in the app too: Einstellungen → System shows it (navi.privacyUrl).
        buildConfigField("String", "PRIVACY_URL", "\"" + providers.gradleProperty("navi.privacyUrl").getOrElse("") + "\"")
        // The sideload build updates itself from this repository's GitHub releases (update/Updater; a fork names its own).
        if (!play) buildConfigField("String", "UPDATE_REPO", "\"" + providers.gradleProperty("navi.updateRepo").getOrElse("pburkhalter/NaviAndroidTV") + "\"")
    }

    // The Play build's own pieces: its plugin catalog (src/play/kotlin, the sideload's in src/full/kotlin with the
    // self-update, which Play forbids: src/play/kotlin has its stub), its banner
    // (src/play/res) and a manifest laid over main's that removes the components and permissions Play does not get (src/play/AndroidManifest.xml).
    sourceSets["main"].kotlin.srcDir(if (play) "src/play/kotlin" else "src/full/kotlin")
    // The sideload build's own: the self-update's permission and receiver (src/full/AndroidManifest.xml) and its tests.
    if (!play) {
        sourceSets["release"].manifest.srcFile("src/full/AndroidManifest.xml")
        sourceSets["debug"].manifest.srcFile("src/full/AndroidManifest.xml")
        sourceSets["test"].kotlin.srcDir("src/testFull/kotlin")
    }
    if (play) {
        // Its leanback banner with the app's name (Play's TV-BN; tools/storeshots/graphics.py makes it).
        sourceSets["main"].res.srcDir("src/play/res")
        sourceSets["release"].manifest.srcFile("src/play/AndroidManifest.xml")
        sourceSets["debug"].manifest.srcFile("src/play/AndroidManifest.xml")
    }

    signingConfigs {
        if (play && upload["storeFile"] != null) create("upload") {
            storeFile = rootProject.file(upload.getValue("storeFile"))
            storePassword = upload["storePassword"]
            keyAlias = upload["keyAlias"]
            keyPassword = upload["keyPassword"] ?: upload["storePassword"]
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key here; scripts/sign.sh re-signs it with Navi's release key (v3 rotation
            // from the old debug key, signing/lineage.bin). The box only accepts the release-signed APK.
            // A Play build signs with the upload key when there is one (Play re-signs with the app signing key).
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/**", "kotlin/**", "DebugProbesKt.bin", "**.kotlin_builtins")
        // One universal APK for every TV. Its only native code is the Tailscale library (plugins/tailscale, ≈ 16 MB per
        // ABI, loaded only in the `:tailnet` process while remote access runs): compressed in the APK and extracted at
        // install, so a download (GitHub, Downloader, „Auf anderem Fernseher installieren“) carries ≈ 6 MB per ABI, not 16.
        jniLibs.useLegacyPackaging = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    // JVM unit tests: android.jar's stubs (Log, I18n's Resources) answer defaults instead of throwing.
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // No runtime null-check intrinsics: smaller and faster code on the A53.
        freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
}

dependencies {
    implementation(project(":core"))
    // Plugins: each external service is its own module behind the core interfaces.
    implementation(project(":plugins:jellyfin"))
    implementation(project(":plugins:homeassistant"))
    implementation(project(":plugins:samsungtv"))
    implementation(project(":plugins:spotify"))
    implementation(project(":plugins:seerr"))
    implementation(project(":plugins:tailscale"))
    // Not in the Play build (docs/release/play-store.md → Policy): the box shell's CEC, the Swisscom box's live TV
    // (its log through the shell, an operator's private app), PlayStation's and Nintendo's unofficial logins.
    if (!play) {
        implementation(project(":plugins:cec"))
        implementation(project(":plugins:psn"))
        implementation(project(":plugins:nintendo"))
        implementation(project(":plugins:swisscomtv"))
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}
