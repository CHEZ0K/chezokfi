plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.quackify.backend.library"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    ndkVersion = "30.0.16248370"
    buildToolsVersion = "37.0.0"
}

dependencies {
    api(project(":krespot-api"))
    api(project(":krespot-model"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
}
