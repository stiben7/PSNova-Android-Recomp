/* the defaults that differ by platform, where neither a setting nor an environment variable says (C and C++).
 * Android (ANDROID-PERF-01): no anisotropic filtering (16x is costly on phone GPUs). Mailbox on Vulkan everywhere: on
 * Android a FIFO swapchain keeps its queue full, and a finished frame waited 42 ms for the 60 Hz screen (Odin 2 Portal,
 * 2026-12-20). Mailbox is reported to show frames out of order and to flicker on a Mali: V-Sync in the settings there. The settings "anisotropy" / "present_mode" and RECOMP_ANISO / RECOMP_PRESENT_MODE
 * still win. */
#ifndef PLATFORM_DEFAULTS_H
#define PLATFORM_DEFAULTS_H

#ifdef __ANDROID__
#define DEFAULT_ANISOTROPY 1
#define DEFAULT_VULKAN_MAILBOX 1
#else
#define DEFAULT_ANISOTROPY 16
#define DEFAULT_VULKAN_MAILBOX 1
#endif

#define DEFAULT_STR_(x) #x
#define DEFAULT_STR(x) DEFAULT_STR_(x)
#define DEFAULT_ANISOTROPY_STR DEFAULT_STR(DEFAULT_ANISOTROPY)

#endif
