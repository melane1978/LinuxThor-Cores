import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
  if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { load(it) }
  }
}

val resolvedVersionCode = (findProperty("coresVersionCode") as String?)?.toIntOrNull() ?: 26122200
val resolvedVersionName = (findProperty("coresVersionName") as String?)?.takeIf { it.isNotBlank() } ?: "2026.12.22"

android {
  namespace = "com.linuxthor.cores"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.linuxthor.cores"
    minSdk = 30
    targetSdk = 35
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName
    ndk {
      abiFilters += listOf("arm64-v8a")
    }
  }

  signingConfigs {
    val envStorePath = System.getenv("CORES_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val propStorePath = keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() }
    val storePath = envStorePath ?: propStorePath
    if (storePath != null && file(storePath).exists()) {
      create("release") {
        storeFile = file(storePath)
        storePassword = System.getenv("CORES_KEYSTORE_PASSWORD")
          ?: keystoreProperties.getProperty("storePassword")
        keyAlias = System.getenv("CORES_KEY_ALIAS")
          ?: keystoreProperties.getProperty("keyAlias")
        keyPassword = System.getenv("CORES_KEY_PASSWORD")
          ?: keystoreProperties.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    jniLibs {
      // Extract bundled libretro .so cores into nativeLibraryDir for dlopen
      useLegacyPackaging = true
    }
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  implementation(libs.libretrodroid)
}
