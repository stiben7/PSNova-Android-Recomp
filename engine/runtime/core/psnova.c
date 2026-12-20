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
#include <pthread.h>
#include <string.h>
#include <stdlib.h>

int display_frame_rate(void);   /* display.c: the rate in effect */

static volatile unsigned fps = 60;
static volatile float cam = 1.0f, glow = 1.0f;

unsigned psn_fps(void) { return fps; }
unsigned psn_vblank_hz(void) { return fps >= 120 ? 120 : 60; }

/* The game's clock: each frame it counts the vblanks since the last one. On the 120 Hz grid a vblank is half as long, so
 * the rate it divides by is twice the panel's 59.94 (without this the game ran at double speed at 120 fps). */
void psn_vblank_rate(uint32_t *rate) {   /* (a VFP register: a float's bits) */
	float r;
	if (psn_vblank_hz() <= 60) return;
	memcpy(&r, rate, 4); r *= 2.0f; memcpy(rate, &r, 4);
}

/* Some timers add the vblanks themselves, as 60ths of a second. One vblank at 120 Hz is half of that: the odd one waits for
 * the next frame, so such a timer stands still every other frame and keeps its speed. The game handles 0 (its first frame). */
uint32_t psn_sixtieths(uint32_t timer, uint32_t vblanks) {
	static uint32_t half[6];   /* (the frame manager has six timers) */
	if (psn_vblank_hz() <= 60 || timer >= 6) return vblanks;
	const uint32_t n = vblanks + half[timer];
	half[timer] = n & 1;
	return n >> 1;
}

/* The count of vblanks since the start, which the game also reads by itself: a held button repeats by it (menus moved twice
 * as fast at 120 fps), and some effects and texts are timed by it. It stays a count of 60ths. A switch of the rate starts a
 * new stretch from where the count is, so it never jumps. */
#define VBLANK_COUNT 0x8249d100u
static pthread_mutex_t tick_m = PTHREAD_MUTEX_INITIALIZER;
static uint32_t tick_raw, tick_out; static int tick_fast;
static uint32_t ticks_at(uint32_t raw) { return tick_out + (uint32_t)((int32_t)(raw - tick_raw) >> tick_fast); }
uint32_t psn_ticks(uint32_t raw) {
	pthread_mutex_lock(&tick_m);
	const uint32_t t = ticks_at(raw);
	pthread_mutex_unlock(&tick_m);
	return t;
}
static void ticks_follow(uint32_t raw) {
	const int fast = psn_vblank_hz() > 60;
	if (fast == tick_fast) return;   /* (only this thread writes it) */
	pthread_mutex_lock(&tick_m);
	tick_out = ticks_at(raw); tick_raw = raw; tick_fast = fast;
	pthread_mutex_unlock(&tick_m);
}

uint32_t psn_shutter(uint32_t f) { return f > 60 ? 60 : f; }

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

/* The HUD is the game's 2D draws (w = 1) into the shown frame: on a narrower screen shape they move in with the trimmed
 * sides (gfx_gpu.c hud_layout, gfx/screen_shape.h). Set before the first draw reads it; launch.txt can still override it. */
__attribute__((constructor)) static void psnova_env(void) { setenv("RECOMP_HUD_DRAWS", "2d", 0); }

void psnova_frame(void) {
	fps = (unsigned)display_frame_rate();
	ticks_follow(RD32(VBLANK_COUNT));
	cam = setting("camera_speed", 1.0f, 0.25f, 1.5f) * stick_at(fps);
	glow = setting("bloom", 1.0f, 0.0f, 1.0f);
	const uint32_t m = RD32(FRAME_MANAGER);
	if (m) { const uint32_t v = RD32(m + TARGET_FPS); if (v != fps && (v == 30 || v == 60 || v == 120)) WR32(m + TARGET_FPS, fps); }
}
