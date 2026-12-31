plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.gradle) apply false

}

android {
    namespace = "applet.android"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.moksha.a45732533995ef0bbf892"
        minSdk = 26
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        targetSdk = 37
        manifestPlaceholders["labelSuffix"] = ""
    }
    flavorDimensions += "runtime"
    productFlavors {
        create("standalone") { dimension = "runtime" }
        create("lite") { dimension = "runtime"; applicationIdSuffix = ".lite" }
    }
    for (variant in listOf("standaloneDeveloper", "standaloneRelease", "liteDeveloper", "liteRelease"))
        sourceSets.maybeCreate(variant).assets.srcDir("build/generated/moksha/${variant}Assets")
    buildTypes {
        create("developer") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            manifestPlaceholders["labelSuffix"] = " (Dev)"
            matchingFallbacks.add("release")
        }
    }
    buildFeatures { compose = false }
    sourceSets.getByName("main").java.srcDir("build/generated/moksha/java")
    sourceSets.getByName("main").assets.srcDir("build/generated/moksha/assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents.beforeVariants { it.enable = it.buildType in setOf("developer", "release") }

dependencies {
    implementation("computer.nirvana.moksha:diagnostics:0.12.0")
    add("standaloneRuntimeOnly", "computer.nirvana.moksha:provider-embedded:0.12.0")
    add("liteRuntimeOnly", "computer.nirvana.moksha:provider-shared:0.12.0")
    implementation("computer.nirvana.moksha:sdk-java:0.12.0")
    implementation(libs.androidx.activity)

}
