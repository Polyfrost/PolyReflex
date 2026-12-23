plugins {
    id("org.polyfrost.mod")
    kotlin("jvm")
}

// Polydium provides the Vulkan backend before 26.2
val needsPolydium = sc.current.parsed < "26.2"

// opt-in for testing unreleased Polydium builds from its publishToMavenLocal, e.g. -Pdeps.polydium_local=1.4.33
val polydiumLocal = providers.gradleProperty("deps.polydium_local").orNull

polyfrost {
    fabricApi = false
    // released versions have no v prefix on Modrinth
    publishing { versionNumber = "{version}" }
    if (needsPolydium) {
        modJson { onlyOn("fabric") { depends("polydium", ">=1.4.33") } }
        publishing { modrinth { requires("polydium") } }
        // Fabric Loader refuses to boot the test without Polydium, which in turn needs Fabric API and OneConfig
        tests { mixinTest = false }
    }
}

dependencies {
    modCompileOnly(
        if (polydiumLocal != null) "org.polyfrost:polydium:$polydiumLocal+${sc.current.version}"
        else "maven.modrinth:polydium:${polyfrost.prop("deps.polydium")}"
    )
    polyfrost.propOrNull("deps.lwjgl_vulkan")?.let { compileOnly("org.lwjgl:lwjgl-vulkan:$it") { isTransitive = false } }
}
