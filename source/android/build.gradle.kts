plugins {
    id("com.android.application") version "9.5.3" apply false
    // Kotlin 2.4 removes the Kotlin 1.9 language mode used by the app.
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
}
