plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pachi.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pachi.tv"
        minSdk = 22
        targetSdk = 35
        versionCode = 56
        versionName = "1.55"
    }

    // Dos launchers: Ziota (la casa) y Solari (el trabajo). Comparten lo de src/main (Prender PC, el botón Inicio,
    // los botones del control, fondos y logos); las pantallas de cada uno están en src/pachi y src/trabajo.
    flavorDimensions += "marca"
    productFlavors {
        create("pachi") {
            dimension = "marca"
            applicationId = "com.pachi.tv"
            versionCode = 67
            versionName = "2.0.10"
            proguardFile("reglas-pachi.pro")
        }
        create("trabajo") {
            dimension = "marca"
            applicationId = "com.pachi.tv.trabajo"
        }
    }

    buildTypes {
        release {
            // Achica el APK; se firma con la clave de debug para poder instalarlo con adb.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Para los códigos QR de la vitrina de Solari (Ziota no la necesita)
    "trabajoImplementation"("com.google.zxing:core:3.5.3")
}
