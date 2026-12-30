plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The release workflow sets both, see docs/RELEASING.md. A secret that is not set arrives as an empty string.
val releaseKeystore = System.getenv("RELEASE_KEYSTORE_FILE").orEmpty()
val releaseKeystorePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD").orEmpty()
require(releaseKeystore.isEmpty() == releaseKeystorePassword.isEmpty()) {
    "Set both RELEASE_KEYSTORE_FILE and RELEASE_KEYSTORE_PASSWORD, or neither."
}

android {
    namespace = "club.lasttap.agent"
    compileSdk = 35

    defaultConfig {
        applicationId = "club.lasttap.agent"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }

    signingConfigs {
        if (releaseKeystore.isNotEmpty()) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = releaseKeystorePassword
                keyAlias = "lasttap"
                // A PKCS12 keystore has one password for the store and the key.
                keyPassword = releaseKeystorePassword
            }
        }
    }

    buildTypes {
        release {
            // The Anthropic SDK uses reflection (Jackson); keep minification off until rules are written.
            isMinifyEnabled = false
            // Without the release key, a local release build is signed with your debug key.
            signingConfig = signingConfigs.getByName(if (releaseKeystore.isEmpty()) "debug" else "release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }

    androidResources { generateLocaleConfig = true }

    // Languages are switched inside the app, so every APK must carry all of them.
    bundle { language { enableSplit = false } }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    packaging {
        resources.excludes += setOf(
            "META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST",
            "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.anthropic)
    coreLibraryDesugaring(libs.desugar)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Android ships org.json, but unit tests only get empty stubs of it.
    testImplementation(libs.json)
}
