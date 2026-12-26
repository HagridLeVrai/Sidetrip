plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.hagridlevrai.sidetrip.probe"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 23
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
