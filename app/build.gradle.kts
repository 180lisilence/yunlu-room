plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
}

import java.util.Properties

// Release signing lives in an untracked local file (keystore.properties); the
// keystore itself stays outside the repo. Missing file => release falls back to
// debug signing so CI/local builds still assemble.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) load(keystorePropsFile.inputStream())
}
val hasReleaseKey = keystorePropsFile.exists() && keystoreProps.getProperty("storeFile") != null

android {
    namespace = "com.yunlu.kongjian"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yunlu.kongjian"
        minSdk = 24
        targetSdk = 35
        versionCode = 31013
        versionName = "3.1.0.013"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    // APK 输出文件名带版本号：云麓空间-v{versionName}-{variant}.apk
    applicationVariants.all {
        val variant = this
        outputs.all {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            output.outputFileName = "云麓空间-v${variant.versionName}-${variant.name}.apk"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        encoding = "UTF-8"
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        // Existing deprecated-icon and deprecation warnings must not fail the build.
        abortOnError = false
        warningsAsErrors = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = false
            isIncludeAndroidResources = false
        }
    }
}

dependencies {
    // AndroidX core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    // Compose (BOM manages versions)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Shizuku (optional enhanced operations: freeze / force-stop / silent install)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // No Worker is registered, so the runtime was dead weight (~280KB). Kept out
    // of the build until periodic tasks actually exist.

    // Local JVM tests for the pure clean/update rules (`gradlew testReleaseUnitTest`).
    testImplementation("junit:junit:4.13.2")
}

/**
 * SBOM 收据：导出 release 运行时依赖清单（group:name:version，排序去重），
 * 落到 build/reports/bom-dependencies.txt，供 CVE 核对与可复现构建留档。
 * 不引入外部 SBOM 插件，避免额外网络插件依赖。
 */
tasks.register("exportReleaseBom") {
    group = "reporting"
    description = "导出 release 运行时依赖清单到 build/reports/bom-dependencies.txt"
    val releaseRuntime = configurations.getByName("releaseRuntimeClasspath")
    doLast {
        val outDir = layout.buildDirectory.dir("reports").get().asFile
        outDir.mkdirs()
        val outFile = outDir.resolve("bom-dependencies.txt")
        val lines = releaseRuntime.resolvedConfiguration.resolvedArtifacts
            .map { art ->
                val id = art.moduleVersion.id
                "${id.group}:${id.name}:${id.version}"
            }
            .distinct()
            .sorted()
        outFile.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)
    }
}
