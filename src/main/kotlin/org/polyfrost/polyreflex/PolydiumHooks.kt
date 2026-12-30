package org.polyfrost.polyreflex

import org.lwjgl.system.MemoryStack
import org.lwjgl.vulkan.VkDevice
import org.lwjgl.vulkan.VkDeviceCreateInfo
import org.lwjgl.vulkan.VkPhysicalDevice
import org.lwjgl.vulkan.VkPresentInfoKHR
import org.lwjgl.vulkan.VkQueue
import org.lwjgl.vulkan.VkSubmitInfo2
import org.lwjgl.vulkan.VkSwapchainCreateInfoKHR
import org.polyfrost.polydium.api.PolydiumVulkanHooks

class PolydiumHooks : PolydiumVulkanHooks {
    // presents never overlap, since Vulkan requires the queue to be externally synchronized
    private var reflexPresent = false

    override fun beforeCreateDevice(physicalDevice: VkPhysicalDevice, info: VkDeviceCreateInfo, stack: MemoryStack) {
        LowLatency.addDeviceExtensions(physicalDevice, info, stack)
    }

    override fun beforeCreateSwapchain(device: VkDevice, info: VkSwapchainCreateInfoKHR, stack: MemoryStack) {
        LowLatency.beforeSwapchainCreate(device, info, stack)
    }

    override fun afterCreateSwapchain(device: VkDevice, swapchain: Long, stack: MemoryStack) {
        LowLatency.afterSwapchainCreate(device, swapchain, stack)
    }

    override fun beforeDestroySwapchain(device: VkDevice, swapchain: Long) {
        LowLatency.swapchainDestroyed()
    }

    override fun beforeQueueSubmit(queue: VkQueue, submits: VkSubmitInfo2.Buffer, stack: MemoryStack) {
        LowLatency.beforeSubmit(submits, stack)
    }

    override fun beforePresent(queue: VkQueue, info: VkPresentInfoKHR, stack: MemoryStack) {
        reflexPresent = LowLatency.beforePresent(queue, info, stack)
    }

    override fun afterPresent(queue: VkQueue, info: VkPresentInfoKHR, result: Int, stack: MemoryStack) {
        if (reflexPresent) {
            LowLatency.afterPresent(stack)
        }
    }

    override fun allowPresentThread(): Boolean = LowLatency.allowsDeferredAcquire()

    override fun frameHandedOff() {
        LowLatency.frameHandedOff()
    }

    override fun presentingHandedOffFrame() {
        LowLatency.onPresentThread()
    }
}
