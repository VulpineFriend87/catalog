plugins {
    `java-library`
    alias(libs.plugins.shadow)
    alias(libs.plugins.lombok) apply false
    alias(libs.plugins.pluginyml) apply false
}

allprojects {

    apply(plugin = "java-library")

    group = "top.vulpine"
    version = "1.0.0-beta.1"

    repositories {
        mavenLocal()
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.tcoded.com/releases")
        maven("https://repo.okaeri.cloud/releases")
        maven("https://repo.vulpine.top/repository/maven-open/")
    }

    configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    tasks.withType<JavaCompile> {
        options.release.set(17)

        // Lamp resolves command parameter names by reflection.
        options.compilerArgs.add("-parameters")
        options.encoding = "UTF-8"
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }

}

dependencies {
    implementation(project(":paper"))
    implementation(project(":velocity"))
}

tasks {

    jar {
        enabled = false
    }

    shadowJar {
        archiveFileName.set("Catalog-${project.version}.jar")

        val basePackage = "top.vulpine.catalog.libs"
        fun shade(original: String, shaded: String) {
            relocate(original, "${basePackage}.${shaded}")
        }

        shade("eu.okaeri", "okaeri")
        shade("org.bstats", "bstats")
        shade("com.tcoded.folialib", "folialib")
        shade("org.yaml.snakeyaml", "snakeyaml")
        shade("top.vulpine.commons", "commons")
        shade("revxrsal.commands", "lamp")
        shade("redis.clients", "redis")
        shade("org.apache.commons.pool2", "pool2")
        shade("org.json", "json")
    }

    build {
        dependsOn(shadowJar)
    }

}
