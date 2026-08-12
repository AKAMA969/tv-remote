plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.gatu.tvremote"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gatu.tvremote"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("release") {
            // Kept outside the repository. Releases must keep using this key —
            // a different signature makes updates fail until the app is removed.
            val keystore = file(
                providers.gradleProperty("tvremote.keystore")
                    .getOrElse("${System.getProperty("user.home")}/.tv-remote-release.jks")
            )
            if (keystore.exists()) {
                storeFile = keystore
                storePassword = providers.gradleProperty("tvremote.storePassword")
                    .getOrElse("tvremote")
                keyAlias = providers.gradleProperty("tvremote.keyAlias").getOrElse("tvremote")
                keyPassword = providers.gradleProperty("tvremote.keyPassword")
                    .getOrElse("tvremote")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            // Falls back to the debug key when the release keystore is absent, so
            // a fresh clone can still build something installable.
            signingConfig = signingConfigs.getByName("release")
                .takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            // The three BouncyCastle artifacts each ship this metadata.
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)

    debugImplementation(libs.androidx.ui.tooling)
}
