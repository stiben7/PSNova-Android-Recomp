/* cog_test.c: cc -I ../ui cog_test.c -lm && ./a.out */
#include "cog.h"
#include <stdio.h>
static int bad;
#define CHECK(c) do { if (!(c)) { printf("FAIL %d: %s\n", __LINE__, #c); bad++; } } while (0)
int main(void) {
	const float sz[3][2] = {{1920, 1080}, {800, 360}, {1024, 768}};
	for (int s = 0; s < 3; s++) for (int i = 0; i <= 4; i++) for (int j = 0; j <= 4; j++) for (float z = 0.6f; z <= 2.0f; z += 0.35f) {
		const float w = sz[s][0], h = sz[s][1]; CogPrefs p = {1, 0, 0, z, 1, i / 4.0f, j / 4.0f}, q = p; float x, y, r;
		cog_place(&p, w, h, &x, &y, &r);
		CHECK(x - r >= 0 && y - r >= 0 && x + r <= w && y + r <= h);   /* always whole on screen */
		CHECK(cog_hit(&p, w, h, x, y)); CHECK(!cog_hit(&p, w, h, x + 3 * r + 30, y));
		cog_unplace(&q, w, h, x, y); CHECK(fabsf(q.x - p.x) < 1e-3f && fabsf(q.y - p.y) < 1e-3f);
		cog_unplace(&q, w, h, -500, 9999); CHECK(q.x == 0 && q.y == 1);
		p.on = 0; CHECK(!cog_hit(&p, w, h, x, y));
	}
	CogPrefs n = {1, 0, 0, NAN, 1, NAN, NAN}; float x, y, r; cog_place(&n, 800, 480, &x, &y, &r); CHECK(isfinite(x) && isfinite(y) && r > 0);
	CHECK(!cog_is_drag(3, 3, 40) && cog_is_drag(30, 0, 40));
	printf(bad ? "%d failed\n" : "cog: ok\n", bad); return bad != 0;
}
