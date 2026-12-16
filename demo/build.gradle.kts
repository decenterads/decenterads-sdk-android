plugins {
    id("com.android.application")
}

android {
    namespace = "com.decenterads.demo"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.decenterads.demo"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "SSP_URL", "\"${project.findProperty("sspUrl") ?: "http://10.0.2.2:8080"}\"")
        // UMP debug: the hashed id UMP prints to Logcat for a real test phone (emulators need none)
        buildConfigField("String", "UMP_TEST_DEVICE", "\"${project.findProperty("umpTestDevice") ?: ""}\"")
        buildConfigField("String", "APP_KEY", "\"${project.findProperty("appKey") ?: "android-demo-key"}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":sdk"))
    implementation(project(":consent"))
}
