plugins {
    alias(libs.plugins.android.application)
}

// ./gradlew :demo:assembleDebug -PdemoVersion=2
val demoVersion = providers.gradleProperty("demoVersion").getOrElse("1").toInt()

android {
    namespace = "io.github.hagridlevrai.sidetrip.demo"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "io.github.hagridlevrai.sidetrip.demo"
        minSdk = 26
        targetSdk = 36
        versionCode = demoVersion
        versionName = "0.$demoVersion.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {
    implementation(project(":probe"))
}
