import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// The signing key lives outside the repository: -Ptidebox.signing=<file> or the
// TIDEBOX_SIGNING environment variable name a properties file with storeFile,
// storePassword, keyAlias and keyPassword. Without it release APKs are unsigned.
val signingProps = Properties().apply {
    val path = (findProperty("tidebox.signing") as String?) ?: System.getenv("TIDEBOX_SIGNING")
    if (!path.isNullOrBlank()) file(path).inputStream().use { load(it) }
}

// versionCode and versionName live in ../version.properties, written by
// scripts/release.sh (the code grows by one with every release).
val versionProps = Properties().apply {
    load(providers.fileContents(rootProject.layout.projectDirectory.file("version.properties")).asText.get().reader())
}

android {
    namespace = "dev.tidebox.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "dev.tidebox.app"
        minSdk = 29
        targetSdk = 37
        versionCode = versionProps.getProperty("versionCode").trim().toInt()
        versionName = versionProps.getProperty("versionName").trim()
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (signingProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    // Two builds with the same id and key, so one installs over the other
    // (README, "Two builds"): `store` leaves updates to the store that
    // installed it, `direct` updates itself from the paired server.
    flavorDimensions += "updates"
    productFlavors {
        create("store") {
            dimension = "updates"
            isDefault = true
        }
        create("direct") {
            dimension = "updates"
        }
    }

    // The same source must give the same APK on any machine, so that anyone can
    // check a release (README, "Checking a release"). These two would differ:
    // a list of the libraries encrypted for Google, which stores also refuse,
    // and the commit of the checkout, not known yet when a release is built.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        release {
            vcsInfo.include = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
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
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    androidResources {
        localeFilters += listOf("en", "it")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.biometric)
    implementation(libs.fragment.ktx)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.exifinterface)
    implementation(libs.osmdroid.android)
}
