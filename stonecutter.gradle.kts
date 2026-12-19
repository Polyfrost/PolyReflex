plugins {
    id("dev.kikugie.stonecutter")
    id("org.polyfrost.mod.root")
}

stonecutter active "26.4-fabric" /* [SC] DO NOT EDIT */

polyfrost {
    format { ratchetFrom = "origin/main" }
}

stonecutter parameters {
    replacements {
        string(eval(current.version, ">= 26.3")) {
            replace("com.mojang.blaze3d.vulkan", "com.mojang.renderpearl.backend.vulkan")
            replace("com/mojang/blaze3d/vulkan", "com/mojang/renderpearl/backend/vulkan")
        }
    }
}
