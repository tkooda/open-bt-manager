plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ionecho.openbtmanager.feature.reconnect"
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

dependencies {
    api(project(":core:data"))
    api(project(":core:bluetooth"))
    api(project(":privileged"))

    testImplementation(testFixtures(project(":core:bluetooth")))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
