package com.tunivo.app.about

import android.content.Context

object LegalContent {
    private const val POLICY_ASSET = "legal/privacy_policy.md"
    private const val APACHE_ASSET = "legal/apache-2.0.txt"

    fun privacyPolicy(context: Context): String = context.assets.open(POLICY_ASSET).bufferedReader().use { it.readText() }

    fun apacheLicense(context: Context): String = context.assets.open(APACHE_ASSET).bufferedReader().use { it.readText() }

    /** The "Last updated" line of the policy, shown in About so the date is visible without opening it. */
    fun policyDate(policy: String): String? = Regex("^Last updated:\\s*(.+)$", RegexOption.MULTILINE).find(policy)?.groupValues?.get(1)?.trim()

    data class Library(val name: String, val license: String, val url: String)

    /** Everything that ships inside the app. Keep in step with app/build.gradle.kts. */
    val libraries: List<Library> = listOf(
        Library("Jetpack Compose, AndroidX core, Lifecycle, Activity, Paging, Room, Fragment", "Apache License 2.0", "https://developer.android.com/jetpack"),
        Library("Jetpack CameraX", "Apache License 2.0", "https://developer.android.com/jetpack/androidx/releases/camera"),
        Library("Media3 (ExoPlayer, MediaSession)", "Apache License 2.0", "https://github.com/androidx/media"),
        Library("Material Components icons (Compose icons extended)", "Apache License 2.0", "https://github.com/google/material-design-icons"),
        Library("ZXing core", "Apache License 2.0", "https://github.com/zxing/zxing"),
        Library("Kotlin standard library and kotlinx.coroutines", "Apache License 2.0", "https://github.com/JetBrains/kotlin"),
        Library("Guava", "Apache License 2.0", "https://github.com/google/guava"),
        Library("Manrope typeface", "SIL Open Font License 1.1", "https://github.com/sharanda/manrope"),
        Library("Brand icons (Simple Icons: Instagram, YouTube, X, GitHub)", "CC0 1.0. The names and logos belong to their owners.", "https://simpleicons.org"),
    )
}
