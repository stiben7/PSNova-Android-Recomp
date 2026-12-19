/* pad_bind.c — the pure pad -> Vita button mapping (U11). See pad_bind.h. */
#include <stdio.h>
#include <string.h>
#include <SDL3/SDL_gamepad.h>
#include "pad_bind.h"

static const int defaults[PADB_N] = {   /* in PADB_ order */
	SDL_GAMEPAD_BUTTON_SOUTH, SDL_GAMEPAD_BUTTON_EAST, SDL_GAMEPAD_BUTTON_WEST, SDL_GAMEPAD_BUTTON_NORTH,
	SDL_GAMEPAD_BUTTON_START, SDL_GAMEPAD_BUTTON_BACK,
	SDL_GAMEPAD_BUTTON_DPAD_UP, SDL_GAMEPAD_BUTTON_DPAD_DOWN, SDL_GAMEPAD_BUTTON_DPAD_LEFT, SDL_GAMEPAD_BUTTON_DPAD_RIGHT,
	SDL_GAMEPAD_BUTTON_LEFT_STICK, SDL_GAMEPAD_BUTTON_RIGHT_STICK,
	PAD_TRIGGER_LEFT, PAD_TRIGGER_RIGHT,                                  /* L, R */
	SDL_GAMEPAD_BUTTON_LEFT_SHOULDER, SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER,  /* L2, R2 (the touch cursor) */
	SDL_GAMEPAD_BUTTON_GUIDE,                                             /* PS */
};
int pad_bind_default(int padb) { return padb >= 0 && padb < PADB_N ? defaults[padb] : -1; }
int pad_bind_default_swapped(int padb, int swapped) {
	if (swapped && padb >= PADB_L && padb <= PADB_R2) return defaults[padb < PADB_L2 ? padb + 2 : padb - 2];   /* (the pairs trade places) */
	return pad_bind_default(padb);
}
int pad_bind_find(const int map[PADB_N], int button) {
	if (!map || button < 0) return -1;
	for (int i = 0; i < PADB_N; i++) if (map[i] == button) return i;   /* (a hand-edited duplicate: the first wins) */
	return -1;
}
static const struct { const char *name; int button; } names[] = {
	{"south", SDL_GAMEPAD_BUTTON_SOUTH}, {"east", SDL_GAMEPAD_BUTTON_EAST},
	{"west", SDL_GAMEPAD_BUTTON_WEST}, {"north", SDL_GAMEPAD_BUTTON_NORTH},
	{"start", SDL_GAMEPAD_BUTTON_START}, {"back", SDL_GAMEPAD_BUTTON_BACK},
	{"dpad_up", SDL_GAMEPAD_BUTTON_DPAD_UP}, {"dpad_down", SDL_GAMEPAD_BUTTON_DPAD_DOWN},
	{"dpad_left", SDL_GAMEPAD_BUTTON_DPAD_LEFT}, {"dpad_right", SDL_GAMEPAD_BUTTON_DPAD_RIGHT},
	{"left_stick", SDL_GAMEPAD_BUTTON_LEFT_STICK}, {"right_stick", SDL_GAMEPAD_BUTTON_RIGHT_STICK},
	{"left_shoulder", SDL_GAMEPAD_BUTTON_LEFT_SHOULDER}, {"right_shoulder", SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER},
	{"left_trigger", PAD_TRIGGER_LEFT}, {"right_trigger", PAD_TRIGGER_RIGHT}, {"guide", SDL_GAMEPAD_BUTTON_GUIDE},
};
int pad_bind_name_button(const char *name) {
	if (!name) return -1;
	for (unsigned i = 0; i < sizeof names / sizeof *names; i++) if (!strcmp(name, names[i].name)) return names[i].button;
	return -1;
}
const char *pad_bind_button_name(int button) {
	for (unsigned i = 0; i < sizeof names / sizeof *names; i++) if (names[i].button == button) return names[i].name;
	return NULL;
}
static const struct { const char *name; int button; } extras[] = {   /* SDL's names for buttons the Vita has no match for */
	{"misc1", SDL_GAMEPAD_BUTTON_MISC1}, {"misc2", SDL_GAMEPAD_BUTTON_MISC2}, {"misc3", SDL_GAMEPAD_BUTTON_MISC3},
	{"misc4", SDL_GAMEPAD_BUTTON_MISC4}, {"misc5", SDL_GAMEPAD_BUTTON_MISC5}, {"misc6", SDL_GAMEPAD_BUTTON_MISC6},
	{"paddle1", SDL_GAMEPAD_BUTTON_RIGHT_PADDLE1}, {"paddle2", SDL_GAMEPAD_BUTTON_LEFT_PADDLE1},
	{"paddle3", SDL_GAMEPAD_BUTTON_RIGHT_PADDLE2}, {"paddle4", SDL_GAMEPAD_BUTTON_LEFT_PADDLE2},
	{"touchpad", SDL_GAMEPAD_BUTTON_TOUCHPAD},
};
const char *pad_input_name(int input, char *buf, int n) {
	const char *known = pad_bind_button_name(input);
	if (known) return known;
	for (unsigned i = 0; i < sizeof extras / sizeof *extras; i++) if (extras[i].button == input) return extras[i].name;
	if (input >= PAD_RAW + PAD_RAW_FIRST && input <= PAD_RAW + PAD_RAW_LAST) snprintf(buf, (size_t)n, "raw%d", input - PAD_RAW);
	else if (input > PAD_KEY && input <= PAD_KEY_LAST) snprintf(buf, (size_t)n, "key%d", input - PAD_KEY);
	else return NULL;
	return buf;
}
int pad_input_from_name(const char *name) {
	if (!name) return -1;
	int v = pad_bind_name_button(name), at = 0;
	if (v >= 0) return v;
	for (unsigned i = 0; i < sizeof extras / sizeof *extras; i++) if (!strcmp(name, extras[i].name)) return extras[i].button;
	if (sscanf(name, "raw%d%n", &v, &at) == 1 && !name[at] && v >= PAD_RAW_FIRST && v <= PAD_RAW_LAST) return PAD_RAW + v;
	if (sscanf(name, "key%d%n", &v, &at) == 1 && !name[at] && v > 0 && v <= PAD_KEY_LAST - PAD_KEY) return PAD_KEY + v;
	return -1;
}
