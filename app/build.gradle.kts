plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Por defecto solo arm64 (móviles). Para el emulador: -Pabis=x86_64
val abis = (findProperty("abis") as String? ?: "arm64-v8a").split(",")

android {
    namespace = "com.comcinco.callscribe"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // -Poriginal: la app que se repartió como APK antes de publicar el código.
        // -Ppuente: la anterior a esa, que solo sirve para dejarle leer sus datos (Handover.kt).
        val bridge = project.hasProperty("puente")
        applicationId = when {
            bridge -> "com.comcinco.llamadachat"
            project.hasProperty("original") -> "com.comcinco.callscribe"
            else -> "io.github.comcinco.callscribe"
        }
        manifestPlaceholders["puente"] = bridge.toString()
        manifestPlaceholders["nombre"] = if (bridge) "Callscribe (anterior)" else "Callscribe"
        // Solo los APK de GitHub se actualizan solos; de la versión de F-Droid se encarga F-Droid.
        buildConfigField("boolean", "SELF_UPDATE", project.hasProperty("original").toString())
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.5.0"
        ndk { abiFilters += abis }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        System.getenv("LLAMADACHAT_KEYSTORE")?.let { ks ->
            create("release") {
                storeFile = file(ks)
                storePassword = System.getenv("LLAMADACHAT_KEYSTORE_PASSWORD")
                keyAlias = "llamadachat"
                keyPassword = System.getenv("LLAMADACHAT_KEYSTORE_PASSWORD")
            }
        }
    }

    if (project.hasProperty("original")) for (type in listOf("debug", "release")) sourceSets[type].setRoot("src/original")

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            vcsInfo.include = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Bloques que Google cifra o que cambian en cada compilación: F-Droid no los admite.
    dependenciesInfo { includeInApk = false; includeInBundle = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // Bibliotecas comprimidas: el APK baja de 37 MB a menos de la mitad.
    packaging { jniLibs { useLegacyPackaging = true } }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250517")
}
