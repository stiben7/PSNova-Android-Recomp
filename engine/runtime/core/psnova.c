/*
 * psnova.c - Phantasy Star Nova (PCSG00351, 1.05): the frame rate, the camera speed and the glow as live settings.
 *
 *   frame_rate    30 | 60 | 120 (default 60)   the game's frame manager keeps its target at [0x82474314] + 0xcc and steps by it,
 *                                              so movement keeps its speed. 120 is experimental.
 *   camera_speed  0.25..1.5 (default 1)        the right stick. The game turns the camera further each second at a higher frame
 *                                              rate, so the stick is turned down there first (stick_at), by feel.
 *   bloom         0..1 (default 1)             how much of the glow is mixed in; the scene gets the rest, so brightness holds.
 * Read once a presented frame (psnova_frame): the menu's choice shows at once.
 */
#include "psnova.h"
#include "rt.h"
#include "settings.h"
#include <string.h>

int display_frame_rate(void);   /* display.c: the rate in effect */

static volatile unsigned fps = 60;
static volatile float cam = 1.0f, glow = 1.0f;

unsigned psn_fps(void) { return fps; }
unsigned psn_vblank_hz(void) { return fps >= 120 ? 120 : 60; }

int psn_camera(int axis) {
	const int v = (int)((float)axis * cam);
	return v > 32767 ? 32767 : v < -32767 ? -32767 : v;
}

void psn_bloom(uint32_t *scene, uint32_t *bloom) {   /* (VFP registers: a float's bits) */
	const float k = glow; float s, b;
	if (k >= 0.999f) return;   /* (the game's own weights, untouched) */
	memcpy(&s, scene, 4); memcpy(&b, bloom, 4);
	s += b * (1.0f - k); b *= k;
	memcpy(scene, &s, 4); memcpy(bloom, &b, 4);
}

static float stick_at(unsigned rate) { return rate >= 120 ? 0.40f : rate >= 60 ? 0.65f : 1.0f; }

#define FRAME_MANAGER 0x82474314u
#define TARGET_FPS 0xccu

static float setting(const char *key, float def, float lo, float hi) {
	const float v = (float)settings_float(key, def);
	return v >= lo ? (v <= hi ? v : hi) : lo;
}

void psnova_frame(void) {
	fps = (unsigned)display_frame_rate();
	cam = setting("camera_speed", 1.0f, 0.25f, 1.5f) * stick_at(fps);
	glow = setting("bloom", 1.0f, 0.0f, 1.0f);
	const uint32_t m = RD32(FRAME_MANAGER);
	if (m) { const uint32_t v = RD32(m + TARGET_FPS); if (v != fps && (v == 30 || v == 60 || v == 120)) WR32(m + TARGET_FPS, fps); }
}
