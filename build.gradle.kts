plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    // Puts KGP 2.4.21 on the build classpath for AGP 9 built-in Kotlin without applying legacy kotlin-android.
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt.android) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.roborazzi) apply false
}

subprojects {
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        // Keep MockWebServer local and let Robolectric fetch its runtime jars from Maven Central.
        systemProperty("http.nonProxyHosts", "localhost|127.*|[::1]|repo1.maven.org|repo.maven.apache.org")
        for (scheme in listOf("http", "https")) {
            systemProperty("$scheme.proxyHost", "127.0.0.1")
            systemProperty("$scheme.proxyPort", "1")
        }
    }
}
