// Top-level build file for POFSensorApp.
// Module-specific Android + Kotlin + Compose plugins are declared per-module
// to keep the root build lean. All versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
