/* screen_shape_test.c - a narrower screen shape (gfx/screen_shape.h): how much of the width stays for each setting and
 * screen, and the HUD's move in, which has to stay inside the trimmed picture, keep pieces at the edges their distance
 * from the edge, keep the middle in the middle, and turn back exactly for a finger. */
#include <math.h>
#include <stdio.h>
#include "../gfx/screen_shape.h"
static int fails, n;
static void check(const char *what, int ok) { n++; if (!ok) { fails++; printf("FAILED: %s\n", what); } }
static int near(float a, float b) { return fabsf(a - b) < 1e-4f; }
int main(void) {
	const float c43 = (4.0f / 3.0f) / SHAPE_NATIVE;
	check("4:3 keeps 4:3 of 960:544", near(shape_keep("4:3", 0, 0), c43));
	check("16:9 keeps all", shape_keep("16:9", 0, 0) == 1.0f);
	check("auto on a 16:9 screen keeps all", shape_keep("auto", 1920, 1080) == 1.0f);
	check("auto on a 20:9 phone keeps all", shape_keep("auto", 2400, 1080) == 1.0f);
	check("auto on a 4:3 screen is 4:3", near(shape_keep("auto", 1024, 768), c43));
	check("auto on a 3:2 screen is 3:2", near(shape_keep("auto", 1620, 1080), (3.0f / 2.0f) / SHAPE_NATIVE));
	check("auto before the screen is known keeps all", shape_keep("auto", 0, 0) == 1.0f);
	check("a 1:1 screen stops at 0.75", shape_keep("auto", 1000, 1000) == 0.75f);
	check("16:10 keeps 16:10", near(shape_keep("16:10", 0, 0), 1.6f / SHAPE_NATIVE));
	const float cs[3] = {c43, 1.6f / SHAPE_NATIVE, 0.75f};
	for (int k = 0; k < 3; k++) {
		const float c = cs[k]; char what[96];
		snprintf(what, sizeof what, "c %.3f: the left edge lands on the trimmed left edge", c); check(what, near(shape_f(-1, c), -c));
		snprintf(what, sizeof what, "c %.3f: the right edge lands on the trimmed right edge", c); check(what, near(shape_f(1, c), c));
		snprintf(what, sizeof what, "c %.3f: the middle stays", c); check(what, near(shape_f(0, c), 0));
		snprintf(what, sizeof what, "c %.3f: a piece near the edge keeps its distance", c); check(what, near(shape_f(-0.9f, c) - shape_f(-1, c), 0.1f));
		int mono = 1, back = 1, inside = 1; float last = -2;
		for (int i = 0; i <= 2000; i++) {
			const float x = -1 + i * 0.001f, y = shape_f(x, c);
			if (y < last - 1e-6f) mono = 0;
			last = y;
			if (fabsf(shape_inv(y, c) - x) > 1e-4f) back = 0;
			if (y < -c - 1e-5f || y > c + 1e-5f) inside = 0;
		}
		snprintf(what, sizeof what, "c %.3f: pieces keep their order", c); check(what, mono);
		snprintf(what, sizeof what, "c %.3f: a finger turns back to the same point", c); check(what, back);
		snprintf(what, sizeof what, "c %.3f: everything stays in the trimmed picture", c); check(what, inside);
	}
	check("no trim: nothing moves", shape_f(-0.7f, 1.0f) == -0.7f && shape_inv(0.3f, 1.0f) == 0.3f);
	printf("screen_shape_test: %d checks, %d failed\n", n, fails);
	return fails != 0;
}
