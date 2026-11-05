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

val gtnhModsDir = providers.gradleProperty("gtnhModsDir")
    .orElse(providers.environmentVariable("GTNH_MODS_DIR"))
    .orNull
    ?.let { file(it) }
    ?: throw GradleException("Set -PgtnhModsDir=<GTNH .minecraft/mods path> or GTNH_MODS_DIR.")
val uniMixinsJar = fileTree(gtnhModsDir) {
    include("+unimixins-all-1.7.10-*.jar")
}.files.singleOrNull() ?: throw GradleException("No +unimixins-all-1.7.10-*.jar found in $gtnhModsDir")
val neiJar = fileTree(gtnhModsDir) {
    include("NotEnoughItems-*.jar")
}.files.singleOrNull() ?: throw GradleException("No NotEnoughItems-*.jar found in $gtnhModsDir")

val mixinSpec by extra { "io.github.legacymoddingmc:unimixins:0.1.13:dev" }

dependencies {
    implementation(project(":FullScreenIME-Native"))

    // Compile against the versions supplied by the local GTNH instance; the game provides them at runtime.
    compileOnly(files(uniMixinsJar, neiJar))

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

