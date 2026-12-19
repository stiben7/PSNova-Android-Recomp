/* finger_slots.h: the touchscreen's fingers between the window and the game's looks at the panel */
#include <stdio.h>
#include "finger_slots.h"
static int fails, n;
static void check(int ok, const char *what) { n++; if (!ok) { fails++; printf("FAIL %s\n", what); } else printf("ok   %s\n", what); }
#define MS 1000000ull
int main(void) {
	FingerSlot s[ST_FINGERS] = {0}; int first;
	int k = finger_land(s, 1, 0, 10, 20, 5 * MS);
	check(k == 0 && finger_find(s, 1) == 0 && s[0].x == 10 && s[0].at_ns == 5 * MS, "a finger lands in a slot");
	check(finger_look(&s[0], 6 * MS, &first) == 1 && first, "the first look sees it, and says it is the first");
	check(finger_look(&s[0], 7 * MS, &first) == 1 && !first, "the next look sees it still");
	finger_lift(&s[0], 0, 8 * MS);
	check(!finger_look(&s[0], 9 * MS, &first) && finger_find(s, 1) < 0, "lifted after a look: gone at once");
	finger_land(s, 1, 0, 1, 1, 10 * MS); finger_lift(&s[0], 0, 11 * MS);
	check(s[0].down && finger_find(s, 1) < 0, "a tap between two looks is kept, and its id is free");
	k = finger_land(s, 1, 0, 2, 2, 12 * MS);
	check(k == 1 && finger_find(s, 1) == 1, "the same id again lands in a slot of its own");
	check(finger_look(&s[0], 13 * MS, &first) == 1 && first, "the kept tap is seen once");
	check(!finger_look(&s[0], 14 * MS, &first), "...and only once");
	finger_lift(&s[1], 0, 15 * MS);
	check(!finger_look(&s[1], 15 * MS + FINGER_KEEP_NS, &first) && !first && !s[1].down, "a kept tap that is too old is dropped");
	finger_land(s, 3, 0, 3, 3, 1); finger_lift(&s[0], 1, 2);
	check(!s[0].down, "a cancelled finger is never kept");
	for (int i = 0; i < ST_FINGERS; i++) finger_land(s, 10 + (uint64_t)i, 0, i, i, 1);
	check(finger_land(s, 99, 0, 0, 0, 1) == -1, "a seventh finger is refused");
	finger_clear(s);
	for (k = 0; k < ST_FINGERS && !s[k].down; k++) {}
	check(k == ST_FINGERS, "clearing lets every finger go");
	if (fails) { printf("%d checks FAILED (%d ok)\n", fails, n - fails); return 1; }
	printf("all passed (%d ok)\n", n); return 0;
}
