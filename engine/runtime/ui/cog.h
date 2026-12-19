/*
 * cog.h - the floating settings button: where it sits, what a finger on it does. One layout for window.c (which takes the
 * fingers) and overlay.cpp (which draws it), both from the window's size in points, so a finger always presses what is drawn.
 *
 * A tap opens the settings. A drag moves the button, unless it is locked; where it lands is kept as a share of the window
 * (0..1), so it stays in the same place on another screen size. Start + Select opens the settings with or without it.
 *
 * Settings: "cog" 0 | 1 (default 1), "cog_size" 0.6..2 (default 1), "cog_alpha" 0.15..1 (default 0.7),
 * "cog_style" 0 gear | 1 photon ring | 2 dots (default 0), "cog_lock" 0 | 1 (default 0), "cog_x", "cog_y" 0..1.
 * Plain C, header-only: runtime/tests/cog_test.c checks it.
 */
#ifndef RECOMP_COG_H
#define RECOMP_COG_H
#include <math.h>

#define COG_X_DEFAULT 0.5f
#define COG_Y_DEFAULT 0.0f
enum { COG_GEAR, COG_RING, COG_DOTS, COG_STYLES };

typedef struct { int on, style, lock; float size, alpha, x, y; } CogPrefs;

static inline float cog_clamp(float v, float lo, float hi) { return v >= lo ? (v <= hi ? v : hi) : lo; }   /* (a NaN: lo) */

/* the button's radius and centre in a window of w x h points */
static inline float cog_radius(float w, float h, float size) {
	const float s = w < h ? w : h, r = s * 0.042f;
	return (r < 20.0f ? 20.0f : r) * cog_clamp(size, 0.6f, 2.0f);
}
static inline void cog_place(const CogPrefs *p, float w, float h, float *cx, float *cy, float *r) {
	const float m = 6.0f;
	*r = cog_radius(w, h, p->size);
	*cx = *r + m + cog_clamp(p->x, 0, 1) * (w - 2 * (*r + m));
	*cy = *r + m + cog_clamp(p->y, 0, 1) * (h - 2 * (*r + m));
}
/* the place (0..1) that puts the button's centre at cx, cy */
static inline void cog_unplace(CogPrefs *p, float w, float h, float cx, float cy) {
	const float m = 6.0f, r = cog_radius(w, h, p->size), sx = w - 2 * (r + m), sy = h - 2 * (r + m);
	p->x = sx > 0 ? cog_clamp((cx - r - m) / sx, 0, 1) : 0.5f;
	p->y = sy > 0 ? cog_clamp((cy - r - m) / sy, 0, 1) : 0.5f;
}
/* a little slack around it: a small button is still easy to hit */
static inline int cog_hit(const CogPrefs *p, float w, float h, float x, float y) {
	float cx, cy, r; if (!p->on) return 0;
	cog_place(p, w, h, &cx, &cy, &r); r = r * 1.15f > 24.0f ? r * 1.15f : 24.0f;
	return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r;
}
/* far enough from where it landed to be a drag, not a tap */
static inline int cog_is_drag(float dx, float dy, float r) { return dx * dx + dy * dy > (r * 0.6f) * (r * 0.6f); }
#endif
