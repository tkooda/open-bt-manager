plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ionecho.openbtmanager.core.bluetooth"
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

    testFixtures {
        enable = true
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)

    testFixturesApi(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
