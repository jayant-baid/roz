plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.jayantbaid.roz"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.jayantbaid.roz"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "2.15.2"
    }
    buildTypes {
        release {
            // Personal sideload: signed with this PC's Android key so updates install over the old version.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true } }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
