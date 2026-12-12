import dev.kikugie.loomx.LoomCompatDependencyExtension
import dev.kikugie.loomx.LoomCompatProjectExtension
import groovy.json.JsonOutput

plugins {
    id("dev.kikugie.loom-back-compat")
    id("me.modmuss50.mod-publish-plugin") version "2.2.0"
}

val minecraft = sc.current.version

val modVersion = "0.2.4"
version = "$modVersion+$minecraft"
base.archivesName = "polyreflex"

// opt-in for testing unreleased Polydium builds from its publishToMavenLocal, e.g. -Pdeps.polydium_local=1.4.33
val polydiumLocal = findProperty("deps.polydium_local")

repositories {
    maven("https://maven.fabricmc.net/")
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
    if (polydiumLocal != null) {
        mavenLocal { content { includeGroup("org.polyfrost") } }
    }
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraft")
    dependencies.extensions.getByType<LoomCompatDependencyExtension>().applyMojangMappings()
    modImplementation("net.fabricmc:fabric-loader:0.19.3")
    modCompileOnly(
        if (polydiumLocal != null) "org.polyfrost:polydium:$polydiumLocal+${findProperty("deps.polydium_mc") ?: minecraft}"
        else "maven.modrinth:polydium:${property("deps.polydium")}"
    )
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
            put("polydium", ">=1.4.33")
        }
    }
    val breaks = buildMap {
        put("reflex", "*")
        // older Polydium presents from its own thread without the hooks
        if (sc.current.parsed >= "26.2") {
            put("polydium", "<1.4.33")
        }
    }
    val props = mapOf(
        "version" to version,
        "minecraft" to minecraft,
        "deps" to JsonOutput.toJson(deps),
        "breaks" to JsonOutput.toJson(breaks),
    )
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        // the source quotes `${deps}` and `${breaks}` to stay valid JSON, since Loom parses it unexpanded
        filter { line -> line.replace("\"\${deps}\"", "\${deps}").replace("\"\${breaks}\"", "\${breaks}") }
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
