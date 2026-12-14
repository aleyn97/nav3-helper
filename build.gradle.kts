plugins {
    alias(libs.plugins.multiplatform).apply(false)
    alias(libs.plugins.androidKotlinMultiplatformLibrary).apply(false)
    alias(libs.plugins.compose).apply(false)
    alias(libs.plugins.compose.compiler).apply(false)
    alias(libs.plugins.maven.publish).apply(false)
    alias(libs.plugins.android.application).apply(false)
    alias(libs.plugins.ksp).apply(false)
    alias(libs.plugins.koin.compiler).apply(false)
    // Applied (not just aliased) so apiDump/apiCheck are wired for every published module.
    alias(libs.plugins.binary.compatibility.validator)
}

apiValidation {
    // Samples are not part of the published API surface.
    ignoredProjects += listOf(
        "androidApp",
        "composeApp",
        "child_first",
        "child_second",
    )
}
