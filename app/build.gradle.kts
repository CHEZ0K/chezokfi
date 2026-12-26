import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

abstract class GenerateShortcutsXmlTask : DefaultTask() {

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val resDir = outputDir.get().asFile.resolve("xml")
        resDir.mkdirs()
        resDir.resolve("shortcuts.xml").writeText(SHORTCUTS_TEMPLATE.replace("__APPLICATION_ID__", applicationId.get()))
    }

    private companion object {
        const val SHORTCUTS_TEMPLATE = """<?xml version="1.0" encoding="utf-8"?>
<shortcuts xmlns:android="http://schemas.android.com/apk/res/android">
    <shortcut
        android:shortcutId="home"
        android:enabled="true"
        android:icon="@drawable/ic_shortcut_home"
        android:shortcutShortLabel="@string/home"
        android:shortcutLongLabel="@string/home">
        <intent
            android:action="android.intent.action.VIEW"
            android:data="spotify:home"
            android:targetPackage="__APPLICATION_ID__"
            android:targetClass="com.quackify.app.MainActivity" />
    </shortcut>
    <shortcut
        android:shortcutId="search"
        android:enabled="true"
        android:icon="@drawable/ic_shortcut_search"
        android:shortcutShortLabel="@string/search"
        android:shortcutLongLabel="@string/search">
        <intent
            android:action="android.intent.action.VIEW"
            android:data="spotify:search"
            android:targetPackage="__APPLICATION_ID__"
            android:targetClass="com.quackify.app.MainActivity" />
    </shortcut>
    <shortcut
        android:shortcutId="library"
        android:enabled="true"
        android:icon="@drawable/ic_shortcut_library"
        android:shortcutShortLabel="@string/your_library"
        android:shortcutLongLabel="@string/your_library">
        <intent
            android:action="android.intent.action.VIEW"
            android:data="spotify:library"
            android:targetPackage="__APPLICATION_ID__"
            android:targetClass="com.quackify.app.MainActivity" />
    </shortcut>
</shortcuts>
"""
    }
}

android {
    namespace = "com.quackify.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    val keystoreProperties = Properties()
    val keystorePropertiesFile = rootProject.file("keystore/keystore.properties")
        .takeIf { it.exists() }
        ?: rootProject.file("keystore.properties").takeIf { it.exists() }
        ?: rootProject.file("local.properties")
    if (keystorePropertiesFile.exists()) {
        keystoreProperties.load(FileInputStream(keystorePropertiesFile))
    }

    defaultConfig {
        applicationId = "com.quackify.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 26121315
        versionName = "0.14.26.12.27"
        multiDexEnabled = true

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    flavorDimensions += "islandId"
    productFlavors {
        create("standard") {
            dimension = "islandId"
            applicationId = "com.quackify.app"
            isDefault = true
        }
        create("spotify") {
            dimension = "islandId"
            applicationId = "com.spotify.music"
        }
        create("apple") {
            dimension = "islandId"
            applicationId = "com.apple.android.music"
        }
    }

    signingConfigs {
        create("quackify") {
            val envStoreFile = System.getenv("RELEASE_STORE_FILE")
            val propsStoreFile = keystoreProperties["signing.storeFile"] as String?
            val storePath = when {
                envStoreFile != null && rootProject.file(envStoreFile).exists() -> envStoreFile
                propsStoreFile != null && rootProject.file(propsStoreFile).exists() -> propsStoreFile
                else -> null
            }
            if (storePath != null) {
                storeFile = rootProject.file(storePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                    ?: keystoreProperties["signing.storePassword"] as String?
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                    ?: keystoreProperties["signing.keyAlias"] as String?
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
                    ?: keystoreProperties["signing.keyPassword"] as String?
            } else {
                storeFile = null
                storePassword = null
                keyAlias = null
                keyPassword = null
            }
        }
    }

    val releaseSigning = signingConfigs.getByName("quackify")
        .takeIf { it.storeFile != null }
        ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appName"] = "chezokfi β"
            signingConfig = releaseSigning
        }
        release {
            manifestPlaceholders["appName"] = "chezokfi"
            signingConfig = releaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            optimization {
                enable = true
                keepRules {
                    ignoreFromAllExternalDependencies = false
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    ndkVersion = "30.0.16248370"
    buildToolsVersion = "37.0.0"
}

val islandFlavors = mapOf(
    "spotify" to "com.spotify.music",
    "apple" to "com.apple.android.music"
)

androidComponents {
    onVariants { variant ->
        islandFlavors[variant.flavorName]?.let { id ->
            variant.applicationId.set(id)
        }
        val generateShortcutsXml = tasks.register<GenerateShortcutsXmlTask>(
            "generate${variant.name.replaceFirstChar { it.uppercase() }}ShortcutsXml"
        ) {
            description = "generateShortcutsXML"
            applicationId.set(variant.applicationId)
            outputDir.set(layout.buildDirectory.dir("generated/shortcutsRes/${variant.name}"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(
            generateShortcutsXml,
            GenerateShortcutsXmlTask::outputDir,
        )
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                val appName = "chezokfi"
                val versionName = android.defaultConfig.versionName ?: "1.0.0"
                val flavor = variant.flavorName ?: "standard"
                val type = variant.buildType ?: "debug"
                output.outputFileName.set("$appName-v$versionName-$flavor-$type.apk")
            }
        }
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":krespot-connect"))
    implementation(project(":krespot-player"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.media)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.androidx.profileinstaller)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
