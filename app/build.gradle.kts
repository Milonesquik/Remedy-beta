plugins {
    alias(libs.plugins.android.application)
    // Sin kotlin-android: AGP 9 compila Kotlin de forma integrada.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

base {
    archivesName.set("remedy_beta-1.0")
}

android {
    namespace = "com.projectdeathwish.remedy"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.projectdeathwish.remedy"
        minSdk = 26          // AGSL (API 33+) tendrá respaldo para 26-32
        targetSdk = 36
        versionCode = 1
        versionName = "1.0-beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Sin firma, AGP genera "app-release-unsigned.apk" y Android no lo instala. Para pruebas se firma con la
            // clave de depuración (para publicar en Play Store hará falta una clave propia).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // El jvmTarget de Kotlin sigue automáticamente a esta compatibilidad.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Audio, shaders y modelos de IA se guardan sin comprimir (lectura directa / mmap en el release)
    androidResources {
        noCompress += listOf("mp3", "flac", "wav", "ogg", "glsl", "frag", "vert", "json", "agsl", "tflite", "onnx", "bin")
    }

    packaging {
        jniLibs {
            // Las librerías nativas (ONNX Runtime) se extraen al instalar; en lugar de android:extractNativeLibs
            // en el manifest, que AGP no admite
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // --- Core ---
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.salt.ui.navigation)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.coroutines.android)

    // --- Compose (BOM) ---
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // --- Salt UI ---
    implementation(libs.salt.ui)

    // --- Persistencia ---
    implementation(libs.androidx.datastore.preferences)

    // --- Carátulas y color dinámico ---
    implementation(libs.coil.compose)
    implementation(libs.androidx.palette.ktx)

    // --- Audio: Media3 (se usa a fondo en el Paso 3) ---
    implementation(libs.bundles.media3)

    // --- IA del AutoMix: ONNX Runtime ejecuta Beat This! (pulsos), LinkSeg (estructura) y Demucs (stems) en el dispositivo ---
    implementation(libs.onnxruntime.android)

    // --- Widget (Paso 5) ---
    implementation(libs.bundles.glance)

    // Room + KSP se añaden en el Paso 3 (caché de análisis BPM de MasterDJ).

    // --- Test ---
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
