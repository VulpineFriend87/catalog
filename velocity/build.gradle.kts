plugins {
    alias(libs.plugins.lombok)
}

description = "Velocity frontend for Catalog."

dependencies {
    implementation(project(":core"))

    implementation(libs.okaeri.yaml.snakeyaml)
    implementation(libs.bstats.velocity)
    implementation(libs.commons)
    implementation(libs.lamp.common)
    implementation(libs.jedis) {
        exclude(group = "org.slf4j")
        exclude(group = "com.google.code.gson")
    }
    implementation(libs.lamp.velocity)
    implementation(libs.lamp.brigadier)

    compileOnly(libs.velocity)
    compileOnly(libs.gson)
}

tasks {

    processResources {
        val version = project.version.toString()
        inputs.property("version", version)
        filesMatching("velocity-plugin.json") {
            expand("version" to version)
        }
    }

}
