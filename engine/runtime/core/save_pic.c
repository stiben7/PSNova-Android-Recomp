/*
 * save_pic.c - a small picture of the game for each save, as savedata0/.shot<N>.jpg beside the slot's own .slot<N>.
 * It lies in the save folder, so a backup, an export and an import carry it along. The game never asks for that name.
 */
#include "save_pic.h"
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include "third_party/stb/stb_image.h"
/* (stb_image_write.h declares this with a default argument, which C does not take; jpeg.c holds the code) */
int stbi_write_jpg_to_func(void (*func)(void *context, void *data, int size), void *context, int w, int h, int comp, const void *data, int quality);

int window_snapshot(uint8_t *rgba, uint32_t w, uint32_t h);   /* window.c: the game's newest frame, without the overlay */

#define BYTES ((size_t)SAVE_PIC_W * SAVE_PIC_H * 4)
#define HOLD_S 180.0   /* a picture held longer ago is of another scene */

static pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
static uint8_t held[(size_t)SAVE_PIC_W * SAVE_PIC_H * 4];
static double held_at = -1e9;

static double now_s(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return (double)t.tv_sec + (double)t.tv_nsec / 1e9; }
static void path_of(uint32_t id, char *p, size_t n) { const char *r = getenv("RECOMP_FS"); snprintf(p, n, "%s/savedata0/.shot%u.jpg", r ? r : "fs", id); }

/* a black frame (a fade, a loading screen) is no picture */
static int plain(const uint8_t *p) {
	unsigned lit = 0;
	for (size_t i = 0; i < BYTES; i += 4 * 37) lit += p[i] + p[i + 1] + p[i + 2] > 48;
	return lit < BYTES / (4 * 37) / 50;
}

void save_pic_hold(void) {
	pthread_mutex_lock(&mu);
	const double t = now_s();
	if (t - held_at > 3.0) {   /* (one save opens the dialog more than once: the first picture is the clean one) */
		if (window_snapshot(held, SAVE_PIC_W, SAVE_PIC_H) && !plain(held)) held_at = t;
		else held_at = -1e9;
	}
	pthread_mutex_unlock(&mu);
}

static void put(void *f, void *data, int n) { fwrite(data, 1, (size_t)n, (FILE *)f); }

void save_pic_write(uint32_t id) {
	if (id >= 255) return;   /* (slot 255 holds the game's own settings: it is in no list) */
	char path[1024], part[1040]; path_of(id, path, sizeof path); snprintf(part, sizeof part, "%s.part", path);
	pthread_mutex_lock(&mu);
	int ok = now_s() - held_at < HOLD_S;
	if (!ok) ok = window_snapshot(held, SAVE_PIC_W, SAVE_PIC_H) && !plain(held);
	held_at = -1e9;
	if (ok) {
		for (size_t i = 3; i < BYTES; i += 4) held[i] = 255;
		FILE *f = fopen(part, "wb");
		ok = f && stbi_write_jpg_to_func(put, f, SAVE_PIC_W, SAVE_PIC_H, 4, held, 88);
		if (f && fclose(f)) ok = 0;
		if (ok) ok = rename(part, path) == 0;
		if (!ok) unlink(part);
	}
	if (!ok) unlink(path);   /* (an older save's picture would be wrong: the list shows the cover) */
	pthread_mutex_unlock(&mu);
	fprintf(stderr, "    save picture: slot %u %s\n", id, ok ? "kept" : "has none");
}

void save_pic_remove(uint32_t id) { char p[1024]; path_of(id, p, sizeof p); unlink(p); }

/* any picture, scaled and cut to the list's size */
static int load(const char *path, uint8_t *out) {
	FILE *f = fopen(path, "rb"); if (!f) return 0;
	fseek(f, 0, SEEK_END); const long n = ftell(f); rewind(f);
	uint8_t *file = n > 0 && n < 16 << 20 ? malloc((size_t)n) : 0;
	const int got = file && fread(file, 1, (size_t)n, f) == (size_t)n; fclose(f);
	int w = 0, h = 0, c; uint8_t *px = got ? stbi_load_from_memory(file, (int)n, &w, &h, &c, 4) : 0;
	free(file);
	if (!px) return 0;
	float cw = (float)w, ch = cw * SAVE_PIC_H / SAVE_PIC_W;
	if (ch > (float)h) { ch = (float)h; cw = ch * SAVE_PIC_W / SAVE_PIC_H; }
	const float x0 = ((float)w - cw) / 2, y0 = ((float)h - ch) / 2, sx = cw / SAVE_PIC_W, sy = ch / SAVE_PIC_H;
	for (int y = 0; y < SAVE_PIC_H; y++) for (int x = 0; x < SAVE_PIC_W; x++) {   /* (the mean of 3 x 3 points: smooth when made smaller) */
		unsigned s[3] = {0, 0, 0};
		for (int k = 0; k < 9; k++) {
			int px_x = (int)(x0 + ((float)x + ((float)(k % 3) + 0.5f) / 3) * sx), px_y = (int)(y0 + ((float)y + ((float)(k / 3) + 0.5f) / 3) * sy);
			if (px_x >= w) px_x = w - 1;
			if (px_y >= h) px_y = h - 1;
			const uint8_t *q = px + ((size_t)px_y * (size_t)w + (size_t)px_x) * 4;
			s[0] += q[0]; s[1] += q[1]; s[2] += q[2];
		}
		uint8_t *o = out + (size_t)(y * SAVE_PIC_W + x) * 4;
		o[0] = (uint8_t)(s[0] / 9); o[1] = (uint8_t)(s[1] / 9); o[2] = (uint8_t)(s[2] / 9); o[3] = 255;
	}
	stbi_image_free(px);
	return 1;
}

int save_pic_load(uint32_t id, uint8_t *rgba) { char p[1024]; path_of(id, p, sizeof p); return load(p, rgba); }
int save_pic_cover(uint8_t *rgba) {
	const char *r = getenv("RECOMP_FS"); char p[1024];
	snprintf(p, sizeof p, "%s/app0/sce_sys/pic0.png", r ? r : "fs");
	return load(p, rgba);
}
