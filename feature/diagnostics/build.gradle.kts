plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ionecho.openbtmanager.feature.diagnostics"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
