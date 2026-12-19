/* pad_input_test.c: every input a row can be bound to keeps its name.
 * cc -I ../ui -I <SDL3 include> pad_input_test.c ../ui/pad_bind.c && ./a.out */
#include <stdio.h>
#include <string.h>
#include <SDL3/SDL_gamepad.h>
#include "pad_bind.h"
static int bad;
#define CHECK(c) do { if (!(c)) { printf("FAIL %d: %s\n", __LINE__, #c); bad++; } } while (0)
int main(void) {
	char b[24]; int named = 0;
	for (int i = -5; i < 2000; i++) {
		const char *n = pad_input_name(i, b, sizeof b);
		if (n) { CHECK(pad_input_from_name(n) == i); named++; }
	}
	CHECK(named == 17 + 11 + (PAD_RAW_LAST - PAD_RAW_FIRST + 1) + (PAD_KEY_LAST - PAD_KEY));
	CHECK(!strcmp(pad_input_name(PAD_RAW + 17, b, sizeof b), "raw17"));
	static const char *const no[] = {"", "none", "raw", "raw3", "raw17x", "raw100", "key0", "key-4", "key9999", "x"};
	for (unsigned i = 0; i < sizeof no / sizeof *no; i++) CHECK(pad_input_from_name(no[i]) == -1);
	CHECK(pad_input_from_name(NULL) == -1);
	puts(bad ? "FAILED" : "pad_input_test: ok"); return bad != 0;
}
