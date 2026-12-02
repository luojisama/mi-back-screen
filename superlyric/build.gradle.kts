plugins { id("com.android.library") }

android {
    namespace = "com.backscreen.wallpaper.lyricsapi"
    compileSdk = 36
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.github.HChenX:SuperLyricApi:4.0")
}
