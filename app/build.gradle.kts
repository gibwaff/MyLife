plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "app.mylife.shell"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "app.mylife.shell"
        val repo = providers.gradleProperty("githubRepo").orElse("gibwaff/MyLife").get()
        require(repo.isEmpty() || repo.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")))
        resValue("string", "default_repository", repo)
        resValue("string", "community_repository", "gibwaff/MyLife-catalog")
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("releaseCode").orElse("12").get().toInt()
        versionName = providers.gradleProperty("releaseName").orElse("0.9.0").get()
    }
    signingConfigs {
        if (System.getenv("MYLIFE_KEYSTORE") != null) create("personal") {
            storeFile = file(System.getenv("MYLIFE_KEYSTORE"))
            storePassword = System.getenv("MYLIFE_STORE_PASSWORD")
            keyAlias = System.getenv("MYLIFE_KEY_ALIAS")
            keyPassword = System.getenv("MYLIFE_KEY_PASSWORD")
        }
    }
    buildTypes { getByName("release") { signingConfig = signingConfigs.findByName("personal") } }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.work:work-runtime:2.9.1")
}
