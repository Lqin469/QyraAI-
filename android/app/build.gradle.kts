import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

// 签名材料放在仓库外（../.signing/），绝不进版本库；缺失时退回不签名的 release，CI 也能跑通。
val signingPropsFile: File? = listOf(
    System.getenv("QYRA_KEYSTORE_PROPERTIES")?.takeIf { it.isNotBlank() }?.let { File(it) },
    rootProject.projectDir.parentFile?.resolve(".signing/keystore.properties")
).firstOrNull { it != null && it.exists() }

val signingProps = Properties().apply {
    signingPropsFile?.let { load(FileInputStream(it)) }
}

android {
    namespace = "com.qyra.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.qyra.ai"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            if (signingPropsFile != null) {
                val declared = File(signingProps["storeFile"] as String)
                storeFile = if (declared.isAbsolute) declared
                else File(signingPropsFile.parentFile ?: File("."), declared.path)
                storePassword = signingProps["storePassword"] as String
                keyAlias = signingProps["keyAlias"] as String
                keyPassword = signingProps["keyPassword"] as String
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            if (signingPropsFile != null) signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "kotlin/**")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
