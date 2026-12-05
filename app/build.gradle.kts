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

android {
    namespace = "ch.pburkhalter.navitv"
    compileSdk = 36

    defaultConfig {
        applicationId = "ch.pburkhalter.navitv"
        minSdk = 31
        targetSdk = 34
        versionCode = HISTORY + commitCount
        versionName = System.getenv("NAVI_VERSION")?.removePrefix("v") ?: "1.$commitCount"
        buildConfigField("long", "BUILD_TIME", "${commitTime}L")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key here; scripts/sign.sh re-signs it with Navi's release key (v3 rotation
            // from the old debug key, signing/lineage.bin). The box only accepts the release-signed APK.
            signingConfig = signingConfigs.getByName("debug")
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
    implementation(project(":plugins:cec"))
    implementation(project(":plugins:spotify"))
    implementation(project(":plugins:psn"))
    implementation(project(":plugins:seerr"))
    implementation(project(":plugins:nintendo"))
    implementation(project(":plugins:swisscomtv"))
    implementation(project(":plugins:tailscale"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}
