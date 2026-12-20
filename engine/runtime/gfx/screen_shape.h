#pragma once
/* screen_shape.h - a narrower picture than the game's own (settings "screen_shape": auto | 16:9 | 16:10 | 3:2 | 4:3).
 *
 * The game draws 960 x 544 (about 16:9). For a narrower screen the sides of the picture are trimmed to the chosen shape:
 * for the 3D world that is the same view a narrower camera would give, so nothing is stretched. The HUD would lose what
 * sits at the sides, so its pieces move in (gfx_gpu.c hud_layout): along x, in the game's NDC (-1 left, 1 right), a piece
 * near an edge keeps its distance from that edge of the trimmed picture, and the middle closes up evenly between them.
 * The same map, turned around, takes a finger on the trimmed picture back to the game's touch panel (window.c), so a
 * tap lands on the HUD button it is over. Header only, with no other includes, for the unit test.
 *
 *   c          the share of the width that stays, 0.75 .. 1 (1: the whole picture, nothing moves)
 *   shape_f    a HUD point's x before -> after the move, the trimmed picture spanning -c .. c
 *   shape_inv  the other way: a point on the trimmed picture -> where it is in the game's picture
 */
#include <string.h>

#define SHAPE_NATIVE (960.0f / 544.0f)
#define SHAPE_BAND 0.5f   /* each edge's band (in NDC) that moves as one piece */

/* the share of the width kept for the setting's value and the screen's own size in pixels (auto: 0 x 0 = not known yet) */
static inline float shape_keep(const char *v, unsigned sw, unsigned sh) {
	float a = 0;
	if (!strcmp(v, "4:3")) a = 4.0f / 3.0f;
	else if (!strcmp(v, "3:2")) a = 3.0f / 2.0f;
	else if (!strcmp(v, "16:10")) a = 16.0f / 10.0f;
	else if (!strcmp(v, "16:9")) a = SHAPE_NATIVE;
	else if (sw && sh) a = (float)sw / (float)sh;   /* auto: the screen's own shape */
	if (a <= 0) return 1.0f;
	float c = a / SHAPE_NATIVE;
	if (c > 0.98f) return 1.0f;   /* as wide as the game or wider: the whole picture (2% either way is not worth a trim) */
	return c < 0.75f ? 0.75f : c;
}

static inline float shape_f(float x, float c) {
	const float b = SHAPE_BAND;
	if (c >= 0.999f) return x;
	if (x <= -1.0f + b) return x + (1.0f - c);
	if (x >= 1.0f - b) return x - (1.0f - c);
	return x * (c - b) / (1.0f - b);
}

static inline float shape_inv(float y, float c) {
	const float b = SHAPE_BAND;
	if (c >= 0.999f) return y;
	if (y <= -c + b) return y - (1.0f - c);
	if (y >= c - b) return y + (1.0f - c);
	return y * (1.0f - b) / (c - b);
}
