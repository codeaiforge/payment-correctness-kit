plugins { `kotlin-dsl` }

dependencies {
    // Plugin marker coordinates, so the convention plugins can apply Spotless by id.
    implementation(libs.plugins.spotless.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" })
}
