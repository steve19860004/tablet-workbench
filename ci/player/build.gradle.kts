plugins { id("com.android.application") }
android {
    namespace = "tw.local.player"
    compileSdk = 35
    defaultConfig { applicationId = "tw.local.player"; minSdk = 30; targetSdk = 35; versionCode = 1; versionName = "1" }
    flavorDimensions += "n"
    productFlavors { create("one") { dimension = "n" }; create("two") { dimension = "n"; applicationId = "tw.local.player2" } }
}
