import dev.kikugie.loomx.LoomCompatDependencyExtension
import dev.kikugie.loomx.LoomCompatProjectExtension
import groovy.json.JsonOutput

plugins {
    id("dev.kikugie.loom-back-compat")
    id("me.modmuss50.mod-publish-plugin") version "2.2.0"
}

val minecraft = sc.current.version

val modVersion = "0.2.1"
version = "$modVersion+$minecraft"
base.archivesName = "polyreflex"

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraft")
    dependencies.extensions.getByType<LoomCompatDependencyExtension>().applyMojangMappings()
    modImplementation("net.fabricmc:fabric-loader:0.19.3")
    if (sc.current.parsed < "26.2") {
        compileOnly("org.lwjgl:lwjgl-vulkan:${if (sc.current.parsed >= "26.1") "3.4.1" else "3.3.3"}") { isTransitive = false }
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(if (sc.current.parsed >= "26.1") 25 else 21)
}

tasks.processResources {
    val deps = buildMap {
        put("fabricloader", ">=0.19")
        if (sc.current.parsed < "26.2") {
            put("polydium", "*")
        }
    }
    val props = mapOf(
        "version" to version,
        "minecraft" to minecraft,
        "deps" to JsonOutput.toJson(deps),
    )
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        // the source quotes `${deps}` to stay valid JSON, since Loom parses it unexpanded
        filter { line -> line.replace("\"\${deps}\"", "\${deps}") }
        expand(props)
    }
}

publishMods {
    file = extensions.getByType<LoomCompatProjectExtension>().modJar.flatMap { it.archiveFile }
    displayName = "PolyReflex $modVersion"
    version = modVersion
    changelog = rootProject.file("CHANGELOG.md").readText().substringAfter("## $modVersion\n").substringBefore("\n## ").trim()
    type = STABLE
    modLoaders.add("fabric")
    dryRun = providers.gradleProperty("publish.modrinth.token").orNull == null

    modrinth {
        projectId = "XAsoD2HO"
        accessToken = providers.gradleProperty("publish.modrinth.token")
        minecraftVersions.add(minecraft)
        if (sc.current.parsed < "26.2") requires("polydium")
    }
}
