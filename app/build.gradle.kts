plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.omvapp.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.omvapp.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.4.1"
        base.archivesName.set("OMV-for-android")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 便于直接安装测试：release 也使用 debug 签名。正式发布请替换为自己的签名配置。
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.material)
}
