package org.polyfrost.polyreflex

import java.lang.Boolean.getBoolean
import java.nio.ByteBuffer
import java.util.concurrent.locks.LockSupport
import net.fabricmc.loader.api.FabricLoader
import org.lwjgl.system.MemoryStack
import org.lwjgl.vulkan.GOOGLEDisplayTiming
import org.lwjgl.vulkan.KHRPresentWait
import org.lwjgl.vulkan.KHRSurface
import org.lwjgl.vulkan.VK12
import org.lwjgl.vulkan.VkDevice
import org.lwjgl.vulkan.VkDeviceCreateInfo
import org.lwjgl.vulkan.VkExtensionProperties
import org.lwjgl.vulkan.VkPastPresentationTimingGOOGLE
import org.lwjgl.vulkan.VkPhysicalDevice
import org.lwjgl.vulkan.VkPhysicalDeviceFeatures2
import org.lwjgl.vulkan.VkPhysicalDevicePresentIdFeaturesKHR
import org.lwjgl.vulkan.VkPhysicalDevicePresentWaitFeaturesKHR
import org.lwjgl.vulkan.VkPresentIdKHR
import org.lwjgl.vulkan.VkPresentInfoKHR
import org.lwjgl.vulkan.VkPresentTimeGOOGLE
import org.lwjgl.vulkan.VkPresentTimesInfoGOOGLE
import org.lwjgl.vulkan.VkQueue
import org.lwjgl.vulkan.VkRefreshCycleDurationGOOGLE
import org.lwjgl.vulkan.VkSemaphoreCreateInfo
import org.lwjgl.vulkan.VkSemaphoreTypeCreateInfo
import org.lwjgl.vulkan.VkSemaphoreWaitInfo
import org.lwjgl.vulkan.VkSubmitInfo
import org.lwjgl.vulkan.VkSubmitInfo2
import org.lwjgl.vulkan.VkSurfaceCapabilitiesKHR
import org.lwjgl.vulkan.VkSwapchainCreateInfoKHR
import org.lwjgl.vulkan.VkTimelineSemaphoreSubmitInfo
import org.polyfrost.polydium.api.PolydiumFramerate
import org.slf4j.LoggerFactory

// the private functions are static too, so the per-frame ones compile to plain static calls
object LowLatency {
    private val LOGGER = LoggerFactory.getLogger("PolyReflex")
    private val ENABLED = !getBoolean("polyreflex.off")
    private val BOOST = getBoolean("polyreflex.boost")
    private val DEBUG = getBoolean("polyreflex.debug")
    private const val PRESENT_ID_EXTENSION = "VK_KHR_present_id"
    private val UNLIMITED_FPS = if (FabricLoader.getInstance().isModLoaded("polydium")) PolydiumFramerate.unlimitedCutoff() else 260

    private var nvLowLatency = false
    private var amdAntiLag = false
    private var device: VkDevice? = null
    private var swapchain = 0L

    // counts latency sleeps with Reflex and presented frames in the software fallback
    private var semaphore = 0L
    private var sleepCount = 0L

    @Volatile
    private var frameId = 0L

    @Volatile
    private var presentThread: Thread? = null
    private var handedFrameId = 0L
    private var presentedFrameId = 0L
    private var fpsLimit = 0
    private var sleepModeApplied = false
    private var driverPaced = false
    private var presentPending = false
    private val INPUT_TIMES = LongArray(64)
    private var onScreenFrameId = 0L
    private var ungatedFrames = 0
    private var vsync = false
    private var queuedFrames = 2
    private var lastWantedQueuedFrames = 2
    private var windowMargin = 0L
    private var windowWork = 0L
    private var windowGateWait = 0L
    private var windowStart = 0L
    private var gateCostsFrames = false
    private var windowFrames = 0
    private var refreshNs = 0L
    private var statLatency = 0L
    private var statMargin = 0L
    private var statFrames = 0
    private var statSince = 0L

    @JvmStatic
    private fun frame(): Long = if (Thread.currentThread() === presentThread) handedFrameId else frameId

    @JvmStatic
    fun frameHandedOff() {
        handedFrameId = frameId
    }

    @JvmStatic
    fun onPresentThread() {
        presentThread = Thread.currentThread()
    }

    @JvmStatic
    fun allowsDeferredAcquire(): Boolean = !ENABLED || (reflex() || antiLag()) && fpsLimit == 0

    @JvmStatic
    fun addDeviceExtensions(physicalDevice: VkPhysicalDevice, info: VkDeviceCreateInfo, stack: MemoryStack) {
        if (!ENABLED) {
            return
        }
        val supported = HashSet<String>()
        val count = stack.callocInt(1)
        VK12.vkEnumerateDeviceExtensionProperties(physicalDevice, null as ByteBuffer?, count, null)
        VkExtensionProperties.malloc(count.get(0)).use { properties ->
            VK12.vkEnumerateDeviceExtensionProperties(physicalDevice, null as ByteBuffer?, count, properties)
            for (i in 0 until count.get(0)) {
                supported.add(properties.get(i).extensionNameString())
            }
        }

        val presentWait = VkPhysicalDevicePresentWaitFeaturesKHR.calloc(stack).`sType$Default`()
        val presentId = VkPhysicalDevicePresentIdFeaturesKHR.calloc(stack).`sType$Default`().pNext(presentWait.address())
        val antiLag = VendorVk.antiLagFeatures(stack, presentId.address())
        VK12.vkGetPhysicalDeviceFeatures2(
            physicalDevice,
            VkPhysicalDeviceFeatures2.calloc(stack).`sType$Default`().pNext(if (VendorVk.AMD_ANTI_LAG in supported) antiLag else presentId.address()),
        )

        val added = ArrayList<String>()
        nvLowLatency = VendorVk.NV_LOW_LATENCY_2 in supported
        if (nvLowLatency) {
            added.add(VendorVk.NV_LOW_LATENCY_2)
        }
        amdAntiLag = VendorVk.AMD_ANTI_LAG in supported && VendorVk.antiLagSupported(antiLag)
        if (amdAntiLag) {
            added.add(VendorVk.AMD_ANTI_LAG)
            info.pNext(VendorVk.chain(antiLag, info.pNext()))
        }
        val vendor = added.isNotEmpty()
        if (PRESENT_ID_EXTENSION in supported && presentId.presentId()) {
            added.add(PRESENT_ID_EXTENSION)
            info.pNext(presentId.pNext(info.pNext()).address())
            if (!vendor && KHRPresentWait.VK_KHR_PRESENT_WAIT_EXTENSION_NAME in supported && presentWait.presentWait()) {
                added.add(KHRPresentWait.VK_KHR_PRESENT_WAIT_EXTENSION_NAME)
                info.pNext(presentWait.pNext(info.pNext()).address())
            }
        }
        if (!vendor && GOOGLEDisplayTiming.VK_GOOGLE_DISPLAY_TIMING_EXTENSION_NAME in supported) {
            added.add(GOOGLEDisplayTiming.VK_GOOGLE_DISPLAY_TIMING_EXTENSION_NAME)
        }
        if (added.isEmpty()) {
            return
        }

        val existing = info.ppEnabledExtensionNames()
        val names = stack.mallocPointer((existing?.remaining() ?: 0) + added.size)
        if (existing != null) {
            names.put(existing)
        }
        for (name in added) {
            names.put(stack.UTF8(name))
        }
        info.ppEnabledExtensionNames(names.flip())
    }

    @JvmStatic
    private fun reflex(): Boolean = device != null && swapchain != 0L && semaphore != 0L && nvLowLatency

    @JvmStatic
    private fun antiLag(): Boolean = device != null && swapchain != 0L && amdAntiLag

    @JvmStatic
    private fun gpuSync(): Boolean = ENABLED && !nvLowLatency && !amdAntiLag

    @JvmStatic
    fun beforeSwapchainCreate(vkDevice: VkDevice, info: VkSwapchainCreateInfoKHR, stack: MemoryStack) {
        if (vkDevice !== device) {
            nvLowLatency = nvLowLatency and VendorVk.loadLowLatency(vkDevice)
            amdAntiLag = amdAntiLag and VendorVk.loadAntiLag(vkDevice)
        }
        if (nvLowLatency) {
            info.pNext(VendorVk.swapchainLatencyCreateInfo(stack, info.pNext()))
        }
        vsync = info.presentMode() == KHRSurface.VK_PRESENT_MODE_FIFO_KHR || info.presentMode() == KHRSurface.VK_PRESENT_MODE_FIFO_RELAXED_KHR
        if (vsync && gpuSync()) {
            val capabilities = VkSurfaceCapabilitiesKHR.calloc(stack)
            if (KHRSurface.vkGetPhysicalDeviceSurfaceCapabilitiesKHR(vkDevice.physicalDevice, info.surface(), capabilities) == VK12.VK_SUCCESS) {
                info.minImageCount(capabilities.minImageCount())
            }
        }
    }

    @JvmStatic
    fun afterSwapchainCreate(vkDevice: VkDevice, newSwapchain: Long, stack: MemoryStack) {
        val first = device == null
        device = vkDevice
        swapchain = newSwapchain
        if ((nvLowLatency || gpuSync()) && semaphore == 0L) {
            val type = VkSemaphoreTypeCreateInfo.calloc(stack).`sType$Default`().semaphoreType(VK12.VK_SEMAPHORE_TYPE_TIMELINE)
            val out = stack.callocLong(1)
            val result = VK12.vkCreateSemaphore(vkDevice, VkSemaphoreCreateInfo.calloc(stack).`sType$Default`().pNext(type.address()), null, out)
            if (result != VK12.VK_SUCCESS) {
                LOGGER.warn("Latency reduction disabled: vkCreateSemaphore failed ({})", result)
                return
            }
            semaphore = out.get(0)
        }
        if (nvLowLatency) {
            applySleepMode(vkDevice, stack)
        }
        if (first) {
            LOGGER.info("Latency mode: {}", describeMode(vkDevice))
        }
    }

    private fun describeMode(vkDevice: VkDevice): String = when {
        reflex() -> if (BOOST) "NVIDIA Reflex (VK_NV_low_latency2, boost)" else "NVIDIA Reflex (VK_NV_low_latency2)"

        antiLag() -> "AMD Anti-Lag 2 (VK_AMD_anti_lag)"

        gpuSync() -> {
            val sync = if (vkDevice.capabilities.VK_KHR_present_wait) "VK_KHR_present_wait" else "timeline semaphore"
            val timing = if (vkDevice.capabilities.VK_GOOGLE_display_timing) ", VK_GOOGLE_display_timing" else ""
            "software fallback ($sync$timing)"
        }

        else -> "off"
    }

    @JvmStatic
    fun swapchainDestroyed() {
        swapchain = 0L
        presentPending = false
        onScreenFrameId = frameId
        refreshNs = 0L
    }

    @JvmStatic
    private fun applySleepMode(device: VkDevice, stack: MemoryStack) {
        val result = VendorVk.setLatencySleepMode(device, swapchain, BOOST, if (fpsLimit > 0) 1_000_000 / fpsLimit else 0, stack)
        sleepModeApplied = result == VK12.VK_SUCCESS
        if (!sleepModeApplied) {
            LOGGER.warn("vkSetLatencySleepModeNV failed ({})", result)
        }
    }

    @JvmStatic
    fun frameStart(vanillaFpsLimit: Int) {
        val stack = MemoryStack.stackPush()
        try {
            val limit = if (vanillaFpsLimit > 0 && vanillaFpsLimit < UNLIMITED_FPS) vanillaFpsLimit else 0
            val limitChanged = limit != fpsLimit
            fpsLimit = limit
            val device = device ?: return
            if (reflex()) {
                if (limitChanged) {
                    applySleepMode(device, stack)
                }
                val value = ++sleepCount
                val result = VendorVk.latencySleep(device, swapchain, semaphore, value, stack)
                driverPaced = result == VK12.VK_SUCCESS
                if (driverPaced) {
                    VK12.vkWaitSemaphores(
                        device,
                        VkSemaphoreWaitInfo.calloc(stack).`sType$Default`().semaphoreCount(1).pSemaphores(stack.longs(semaphore)).pValues(stack.longs(value)),
                        1_000_000_000L,
                    )
                }
                frameId++
                marker(device, stack, VendorVk.MARKER_SIMULATION_START)
                marker(device, stack, VendorVk.MARKER_INPUT_SAMPLE)
            } else if (antiLag()) {
                frameId++
                antiLagUpdate(device, stack, VendorVk.ANTI_LAG_STAGE_INPUT)
                driverPaced = true
            } else if (swapchain != 0L && gpuSync()) {
                val capabilities = device.capabilities
                if (presentPending) {
                    presentPending = false
                    if (vsync) {
                        if (capabilities.VK_GOOGLE_display_timing) {
                            waitUntilOnScreen(device, stack, frameId - queuedFrames)
                        }
                    } else if (capabilities.VK_KHR_present_wait) {
                        // the previous frame rather than the one just presented, so the GPU keeps working while this frame is built
                        KHRPresentWait.vkWaitForPresentKHR(device, swapchain, frameId - 1, 100_000_000L)
                    } else if (semaphore != 0L) {
                        VK12.vkWaitSemaphores(
                            device,
                            VkSemaphoreWaitInfo.calloc(stack).`sType$Default`().semaphoreCount(1).pSemaphores(stack.longs(semaphore)).pValues(stack.longs(frameId - 1)),
                            100_000_000L,
                        )
                    }
                }
                if (DEBUG && capabilities.VK_GOOGLE_display_timing) {
                    readPresentTimings(device, stack)
                }
                frameId++
                INPUT_TIMES[(frameId and 63).toInt()] = System.nanoTime()
            }
        } finally {
            stack.close()
        }
    }

    @JvmStatic
    fun limitsFps(): Boolean {
        //? if >=26.1 {
        val renderedFrameId = frameId
        //?} else {
        /*val renderedFrameId = frameId - 1
        *///?}
        val paced = driverPaced
        driverPaced = false
        return paced && (if (reflex()) sleepModeApplied else antiLag()) && presentedFrameId == renderedFrameId
    }

    @JvmStatic
    fun renderStart() {
        val device = device ?: return
        if (reflex()) {
            val stack = MemoryStack.stackPush()
            try {
                marker(device, stack, VendorVk.MARKER_SIMULATION_END)
                marker(device, stack, VendorVk.MARKER_RENDERSUBMIT_START)
            } finally {
                stack.close()
            }
        }
    }

    @JvmStatic
    fun beforeSubmit(submits: VkSubmitInfo2.Buffer, stack: MemoryStack) {
        val id = frame()
        if (id == 0L || !reflex()) {
            return
        }
        for (i in submits.position() until submits.limit()) {
            val submit = submits.get(i)
            submit.pNext(VendorVk.submissionPresentId(stack, id, submit.pNext()))
        }
    }

    @JvmStatic
    fun beforePresent(presentQueue: VkQueue, presentInfo: VkPresentInfoKHR, stack: MemoryStack): Boolean {
        val frameId = frame()
        if (frameId == presentedFrameId) {
            return false
        }
        val device = device ?: return false
        if (reflex()) {
            presentedFrameId = frameId
            marker(device, stack, VendorVk.MARKER_RENDERSUBMIT_END)
            marker(device, stack, VendorVk.MARKER_PRESENT_START)
            if (device.capabilities.VK_KHR_present_id) {
                presentInfo.pNext(
                    VkPresentIdKHR.calloc(stack).`sType$Default`().swapchainCount(1).pPresentIds(stack.longs(frameId)).pNext(presentInfo.pNext()).address(),
                )
            }
            return true
        } else if (antiLag()) {
            presentedFrameId = frameId
            antiLagUpdate(device, stack, VendorVk.ANTI_LAG_STAGE_PRESENT)
        } else if (gpuSync()) {
            presentedFrameId = frameId
            presentPending = true
            if (device.capabilities.VK_KHR_present_id) {
                presentInfo.pNext(
                    VkPresentIdKHR.calloc(stack).`sType$Default`().swapchainCount(1).pPresentIds(stack.longs(frameId)).pNext(presentInfo.pNext()).address(),
                )
            }
            if (!vsync && !device.capabilities.VK_KHR_present_wait && semaphore != 0L) {
                // an empty batch signals once all work submitted before it, this frame included, has finished
                VK12.vkQueueSubmit(
                    presentQueue,
                    VkSubmitInfo.calloc(stack)
                        .`sType$Default`()
                        .pNext(VkTimelineSemaphoreSubmitInfo.calloc(stack).`sType$Default`().pSignalSemaphoreValues(stack.longs(frameId)))
                        .pSignalSemaphores(stack.longs(semaphore)),
                    VK12.VK_NULL_HANDLE,
                )
            }
            if (device.capabilities.VK_GOOGLE_display_timing) {
                presentInfo.pNext(
                    VkPresentTimesInfoGOOGLE.calloc(stack)
                        .`sType$Default`()
                        .swapchainCount(1)
                        .pTimes(VkPresentTimeGOOGLE.calloc(1, stack).presentID(frameId.toInt()))
                        .pNext(presentInfo.pNext())
                        .address(),
                )
            }
        }
        return false
    }

    @JvmStatic
    fun afterPresent(stack: MemoryStack) {
        val device = device ?: return
        marker(device, stack, VendorVk.MARKER_PRESENT_END)
    }

    @JvmStatic
    private fun waitUntilOnScreen(device: VkDevice, stack: MemoryStack, frame: Long) {
        if (ungatedFrames > 0) {
            ungatedFrames--
            readPresentTimings(device, stack)
            return
        }
        val start = System.nanoTime()
        while (readPresentTimings(device, stack) < frame) {
            if (System.nanoTime() - start > 50_000_000L) {
                ungatedFrames = 120
                return
            }
            LockSupport.parkNanos(100_000L)
        }
        windowGateWait += System.nanoTime() - start
    }

    @JvmStatic
    private fun updateQueuedFrames(device: VkDevice, stack: MemoryStack) {
        if (refreshNs == 0L) {
            val refresh = VkRefreshCycleDurationGOOGLE.calloc(stack)
            GOOGLEDisplayTiming.vkGetRefreshCycleDurationGOOGLE(device, swapchain, refresh)
            refreshNs = maxOf(1L, refresh.refreshDuration())
        }
        val now = System.nanoTime()
        val framePeriod = (now - windowStart) / windowFrames
        if (framePeriod > refreshNs * 3 / 2 && windowWork / windowFrames < refreshNs / 2) {
            val wanted = Math.clamp(Math.ceilDiv(windowMargin / windowFrames, refreshNs) - 1, 0L, 4L).toInt()
            if (wanted == lastWantedQueuedFrames) {
                queuedFrames = wanted
            }
            lastWantedQueuedFrames = wanted
            gateCostsFrames = false
        } else if (framePeriod > refreshNs * 11 / 10 && windowGateWait / windowFrames > refreshNs / 16) {
            if (gateCostsFrames && queuedFrames < 4) {
                queuedFrames++
            }
            gateCostsFrames = !gateCostsFrames
        } else {
            gateCostsFrames = false
        }
        windowMargin = 0L
        windowWork = 0L
        windowGateWait = 0L
        windowFrames = 0
        windowStart = now
    }

    @JvmStatic
    private fun readPresentTimings(device: VkDevice, stack: MemoryStack): Long {
        val frame = stack.push()
        try {
            val count = frame.ints(8)
            val timings = VkPastPresentationTimingGOOGLE.calloc(8, frame)
            if (GOOGLEDisplayTiming.vkGetPastPresentationTimingGOOGLE(device, swapchain, count, timings) < 0) {
                return onScreenFrameId
            }
            for (i in 0 until count.get(0)) {
                val timing = timings.get(i)
                onScreenFrameId = maxOf(onScreenFrameId, frameId - (frameId.toInt() - timing.presentID()))
                val latency = timing.actualPresentTime() - INPUT_TIMES[timing.presentID() and 63]
                if (latency > 0L) {
                    windowMargin += timing.presentMargin()
                    windowWork += latency - timing.presentMargin()
                    if (++windowFrames == 64) {
                        updateQueuedFrames(device, frame)
                    }
                }
                statLatency += latency
                statMargin += timing.presentMargin()
                statFrames++
            }
        } finally {
            frame.close()
        }
        val now = System.nanoTime()
        if (DEBUG && now - statSince > 2_000_000_000L && statFrames > 0) {
            LOGGER.info(
                "{} fps, input to screen {} ms, submit to screen {} ms, {} queued frames",
                statFrames * 1_000_000_000L / (now - statSince),
                statLatency / 1e6 / statFrames,
                statMargin / 1e6 / statFrames,
                queuedFrames,
            )
            statSince = now
            statLatency = 0L
            statMargin = 0L
            statFrames = 0
        }
        return onScreenFrameId
    }

    @JvmStatic
    private fun marker(device: VkDevice, stack: MemoryStack, marker: Int) {
        VendorVk.setLatencyMarker(device, swapchain, frame(), marker, stack)
    }

    @JvmStatic
    private fun antiLagUpdate(device: VkDevice, stack: MemoryStack, stage: Int) {
        VendorVk.antiLagUpdate(device, fpsLimit, stage, frame(), stack)
    }
}
