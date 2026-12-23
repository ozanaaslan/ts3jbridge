// TeamSpeak for Linux has a Qt without Vulkan and without the part "Positioning". QtJambi was made for a complete Qt and
// does not load without them. This library stands in for both: it has the one function that is missing, with what Qt
// itself does by default (there is no Vulkan), and a copy of it is called libQt5Positioning.so.5, which QtJambi only
// wants to find. Loaded by QtUiProvider before the rest of QtJambi.
extern "C" __attribute__((visibility("default"))) void *_ZNK20QPlatformIntegration28createPlatformVulkanInstanceEP15QVulkanInstance(const void *, void *) {
    return nullptr;
}
