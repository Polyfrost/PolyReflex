package org.polyfrost.polyreflex;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkDeviceCreateInfo;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPresentInfoKHR;
import org.lwjgl.vulkan.VkQueue;
import org.lwjgl.vulkan.VkSubmitInfo2;
import org.lwjgl.vulkan.VkSwapchainCreateInfoKHR;
import org.polyfrost.polydium.api.PolydiumVulkanHooks;

public final class PolydiumHooks implements PolydiumVulkanHooks {
    // presents never overlap, since Vulkan requires the queue to be externally synchronized
    private boolean reflexPresent;

    @Override
    public void beforeCreateDevice(final VkPhysicalDevice physicalDevice, final VkDeviceCreateInfo info, final MemoryStack stack) {
        LowLatency.addDeviceExtensions(physicalDevice, info, stack);
    }

    @Override
    public void beforeCreateSwapchain(final VkDevice device, final VkSwapchainCreateInfoKHR info, final MemoryStack stack) {
        LowLatency.beforeSwapchainCreate(device, info, stack);
    }

    @Override
    public void afterCreateSwapchain(final VkDevice device, final long swapchain, final MemoryStack stack) {
        LowLatency.afterSwapchainCreate(device, swapchain, stack);
    }

    @Override
    public void beforeDestroySwapchain(final VkDevice device, final long swapchain) {
        LowLatency.swapchainDestroyed();
    }

    @Override
    public void beforeQueueSubmit(final VkQueue queue, final VkSubmitInfo2.Buffer submits, final MemoryStack stack) {
        LowLatency.beforeSubmit(submits, stack);
    }

    @Override
    public void beforePresent(final VkQueue queue, final VkPresentInfoKHR info, final MemoryStack stack) {
        this.reflexPresent = LowLatency.beforePresent(queue, info, stack);
    }

    @Override
    public void afterPresent(final VkQueue queue, final VkPresentInfoKHR info, final int result, final MemoryStack stack) {
        if (this.reflexPresent) {
            LowLatency.afterPresent(stack);
        }
    }

    @Override
    public boolean allowPresentThread() {
        return LowLatency.allowsDeferredAcquire();
    }

    @Override
    public void frameHandedOff() {
        LowLatency.frameHandedOff();
    }

    @Override
    public void presentingHandedOffFrame() {
        LowLatency.onPresentThread();
    }
}
