plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.rastro"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.rastro"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/java")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/java")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        // AV2 (D-38): o LiteRT-LM 0.19.1 traz a kotlin-stdlib 2.4.0, e o Kotlin embutido no AGP 9.3 é o 2.2.0,
        // que lê metadados só até a 2.3. Sem esta opção, toda a biblioteca padrão aparece como incompatível.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(libs.androidx.viewpager)
    implementation(libs.tink.android)
    implementation(libs.zxing.embedded)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.google.play.services.nearby)
    implementation(libs.maplibre)
    implementation(libs.litertlm.android)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
