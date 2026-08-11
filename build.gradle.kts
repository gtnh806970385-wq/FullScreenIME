plugins {
    id("java-library")
    id("com.gtnewhorizons.retrofuturagradle") version "2.0.2"
}

// Compile with Java 8 bytecode target but allow Java 25 API at compile time
tasks.named<JavaCompile>("compileJava") {
    sourceCompatibility = "1.8"
    targetCompatibility = "1.8"
}

val modId = "fullscreenime"
val modName = "FullScreenIME"
val modGroup = "com.fullscreenime"
val modVersion = "1.0.4"

val mixinSpec by extra { "io.github.legacymoddingmc:unimixins:0.1.13:dev" }

dependencies {
    implementation(project(":FullScreenIME-Native"))

    // Use UniMixins from GTNH modpack as compile dependency
    implementation(files("D:/GTNH/GT New Horizons 2.9.0-beta-1/.minecraft/mods/+unimixins-all-1.7.10-0.3.1.jar"))
    // Use NEI from GTNH modpack for search box integration
    implementation(files("D:/GTNH/GT New Horizons 2.9.0-beta-1/.minecraft/mods/NotEnoughItems-2.8.101-GTNH.jar"))

    annotationProcessor("org.ow2.asm:asm-debug-all:5.0.3")
    annotationProcessor("com.google.guava:guava:24.1.1-jre")
    annotationProcessor("com.google.code.gson:gson:2.8.6")
}

tasks {
    build {
        doFirst {
            println("modVersion: $modVersion")
        }
    }
}

minecraft {
    injectedTags.put("MODID", modId)
    injectedTags.put("MODNAME", modName)
    injectedTags.put("MODGROUP", modGroup)
    injectedTags.put("VERSION", modVersion)

    lwjgl3Version = "3.3.2"
    extraRunJvmArguments.add("-ea:${modGroup}")

    username = "Developer"
}

// Bundle native subproject output (Java classes + DLLs) into the main JAR
tasks.jar {
    from(project(":FullScreenIME-Native").sourceSets.main.get().output)
    dependsOn(project(":FullScreenIME-Native").tasks.jar)
    manifest {
        attributes(
            "FMLAT" to "fullscreenime_at.cfg",
            "MixinConfigs" to "mixins.fullscreenime.json"
        )
    }
}

