plugins { id("com.android.application") version "9.5.3" }
android {
    // Compile the same Home implementation embedded by Kvaesitso.
    sourceSets.getByName("main") {
        kotlin.srcDir("../../app/ui/src/main/java/dev/muse")
        assets.srcDir("../../app/ui/src/main/assets")
    }
    namespace = "dev.muse.home"
    testOptions.unitTests.isIncludeAndroidResources = true
    compileSdk { version = release(36) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.muse.home"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    systemProperty("maven.repo.local", rootProject.layout.buildDirectory.dir("test-m2").get().asFile.absolutePath)
    maxHeapSize = "2g"
}
