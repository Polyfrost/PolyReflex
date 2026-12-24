package org.polyfrost.polyreflex

import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.memGetInt
import org.lwjgl.system.MemoryUtil.memPutAddress
import org.lwjgl.system.MemoryUtil.memPutInt
import org.lwjgl.system.MemoryUtil.memPutLong
import org.lwjgl.vulkan.VK12
import org.lwjgl.vulkan.VkDevice

// everything is static so the per-frame calls compile to plain static calls
internal object VendorVk {
    const val NV_LOW_LATENCY_2 = "VK_NV_low_latency2"
    const val AMD_ANTI_LAG = "VK_AMD_anti_lag"

    const val MARKER_SIMULATION_START = 0
    const val MARKER_SIMULATION_END = 1
    const val MARKER_RENDERSUBMIT_START = 2
    const val MARKER_RENDERSUBMIT_END = 3
    const val MARKER_PRESENT_START = 4
    const val MARKER_PRESENT_END = 5
    const val MARKER_INPUT_SAMPLE = 6

    const val ANTI_LAG_STAGE_INPUT = 0
    const val ANTI_LAG_STAGE_PRESENT = 1

    private const val TYPE_LATENCY_SLEEP_MODE_INFO_NV = 1000505000
    private const val TYPE_LATENCY_SLEEP_INFO_NV = 1000505001
    private const val TYPE_SET_LATENCY_MARKER_INFO_NV = 1000505002
    private const val TYPE_LATENCY_SUBMISSION_PRESENT_ID_NV = 1000505005
    private const val TYPE_SWAPCHAIN_LATENCY_CREATE_INFO_NV = 1000505007
    private const val TYPE_PHYSICAL_DEVICE_ANTI_LAG_FEATURES_AMD = 1000476000
    private const val TYPE_ANTI_LAG_DATA_AMD = 1000476001
    private const val TYPE_ANTI_LAG_PRESENTATION_INFO_AMD = 1000476002
    private const val ANTI_LAG_MODE_ON = 1

    private var setLatencySleepMode = 0L
    private var latencySleep = 0L
    private var setLatencyMarker = 0L
    private var antiLagUpdate = 0L

    @JvmStatic
    fun loadLowLatency(device: VkDevice): Boolean {
        setLatencySleepMode = VK12.vkGetDeviceProcAddr(device, "vkSetLatencySleepModeNV")
        latencySleep = VK12.vkGetDeviceProcAddr(device, "vkLatencySleepNV")
        setLatencyMarker = VK12.vkGetDeviceProcAddr(device, "vkSetLatencyMarkerNV")
        return setLatencySleepMode != 0L && latencySleep != 0L && setLatencyMarker != 0L
    }

    @JvmStatic
    fun loadAntiLag(device: VkDevice): Boolean {
        antiLagUpdate = VK12.vkGetDeviceProcAddr(device, "vkAntiLagUpdateAMD")
        return antiLagUpdate != 0L
    }

    @JvmStatic
    private fun struct(stack: MemoryStack, size: Int, sType: Int, pNext: Long): Long {
        val address = stack.ncalloc(8, 1, size)
        memPutInt(address, sType)
        memPutAddress(address + 8, pNext)
        return address
    }

    @JvmStatic
    fun antiLagFeatures(stack: MemoryStack, pNext: Long): Long =
        struct(stack, 24, TYPE_PHYSICAL_DEVICE_ANTI_LAG_FEATURES_AMD, pNext)

    @JvmStatic
    fun antiLagSupported(features: Long): Boolean = memGetInt(features + 16) != 0

    @JvmStatic
    fun chain(struct: Long, pNext: Long): Long {
        memPutAddress(struct + 8, pNext)
        return struct
    }

    @JvmStatic
    fun swapchainLatencyCreateInfo(stack: MemoryStack, pNext: Long): Long {
        val info = struct(stack, 24, TYPE_SWAPCHAIN_LATENCY_CREATE_INFO_NV, pNext)
        memPutInt(info + 16, 1)
        return info
    }

    @JvmStatic
    fun submissionPresentId(stack: MemoryStack, presentId: Long, pNext: Long): Long {
        val info = struct(stack, 24, TYPE_LATENCY_SUBMISSION_PRESENT_ID_NV, pNext)
        memPutLong(info + 16, presentId)
        return info
    }

    @JvmStatic
    fun setLatencySleepMode(device: VkDevice, swapchain: Long, boost: Boolean, minimumIntervalUs: Int, stack: MemoryStack): Int {
        val info = struct(stack, 32, TYPE_LATENCY_SLEEP_MODE_INFO_NV, 0L)
        memPutInt(info + 16, 1)
        memPutInt(info + 20, if (boost) 1 else 0)
        memPutInt(info + 24, minimumIntervalUs)
        return JNI.callPJPI(device.address(), swapchain, info, setLatencySleepMode)
    }

    @JvmStatic
    fun latencySleep(device: VkDevice, swapchain: Long, semaphore: Long, value: Long, stack: MemoryStack): Int {
        val info = struct(stack, 32, TYPE_LATENCY_SLEEP_INFO_NV, 0L)
        memPutLong(info + 16, semaphore)
        memPutLong(info + 24, value)
        return JNI.callPJPI(device.address(), swapchain, info, latencySleep)
    }

    @JvmStatic
    fun setLatencyMarker(device: VkDevice, swapchain: Long, presentId: Long, marker: Int, stack: MemoryStack) {
        val info = struct(stack, 32, TYPE_SET_LATENCY_MARKER_INFO_NV, 0L)
        memPutLong(info + 16, presentId)
        memPutInt(info + 24, marker)
        JNI.callPJPV(device.address(), swapchain, info, setLatencyMarker)
    }

    @JvmStatic
    fun antiLagUpdate(device: VkDevice, maxFps: Int, stage: Int, frameIndex: Long, stack: MemoryStack) {
        val presentation = struct(stack, 32, TYPE_ANTI_LAG_PRESENTATION_INFO_AMD, 0L)
        memPutInt(presentation + 16, stage)
        memPutLong(presentation + 24, frameIndex)
        val data = struct(stack, 32, TYPE_ANTI_LAG_DATA_AMD, 0L)
        memPutInt(data + 16, ANTI_LAG_MODE_ON)
        memPutInt(data + 20, maxFps)
        memPutAddress(data + 24, presentation)
        JNI.callPPV(device.address(), data, antiLagUpdate)
    }
}
