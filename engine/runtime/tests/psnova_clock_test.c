/* psnova_clock_test.c - the game's clock at 30, 60 and 120 fps (core/psnova.c): one second of frames has to add up to one
 * second, in the float frame time and in the counted 60ths, also when frames take longer than one vblank. */
#include <math.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include "../core/psnova.c"
uint8_t *recomp_mem; uint32_t recomp_watch_lo, recomp_watch_hi;
void recomp_watch_write(uint32_t a, uint32_t v, int w) { (void)a; (void)v; (void)w; }
double settings_float(const char *k, double d) { (void)k; return d; }
int display_frame_rate(void) { return (int)fps; }
static int fails, n;
static void check(const char *what, int ok) { n++; if (!ok) { fails++; printf("FAILED: %s\n", what); } }
static void run(unsigned rate, const unsigned *steps, int nsteps) {   /* the frame manager's arithmetic at 0x81a2479c */
	fps = rate;
	const unsigned hz = psn_vblank_hz(); double time = 0; unsigned sixtieths = 0, vb = 0; char what[80];
	for (int i = 0; vb < hz * 10; i++) {
		const unsigned v = steps[i % nsteps], most = hz / 15, c = v > most ? most : v;
		float r = 59.94f; uint32_t bits; memcpy(&bits, &r, 4); psn_vblank_rate(&bits); memcpy(&r, &bits, 4);
		vb += v; time += (float)c / r; sixtieths += psn_sixtieths(0, c);
	}
	const double want = vb / (hz * 0.999);
	snprintf(what, sizeof what, "%u fps, %d kinds of frame: %.3f s of %.3f, %u sixtieths", rate, nsteps, time, want, sixtieths);
	check(what, fabs(time - want) < 0.02 && fabs(sixtieths - want * 59.94) < 1.5);
}
int main(void) {
	const unsigned one[] = {1}, two[] = {2}, mixed[] = {1, 2, 1, 1, 3}, slow[] = {3, 8};
	run(30, two, 1); run(60, one, 1); run(60, mixed, 5); run(120, one, 1); run(120, mixed, 5); run(120, slow, 2);
	check("the shutter keeps 30 and 60", psn_shutter(30) == 30 && psn_shutter(60) == 60);
	check("the shutter stops at 60", psn_shutter(120) == 60);
	/* the count of vblanks: 60 a second at every rate, and no jump when the rate changes */
	{	uint32_t raw = 1000, was = psn_ticks(raw), start;
		const unsigned rates[] = {60, 120, 30, 120, 60}; int jumps = 0, wrong = 0;
		for (int k = 0; k < 5; k++) {
			fps = rates[k]; ticks_follow(raw); start = psn_ticks(raw);
			if (start != was) jumps++;
			const unsigned hz = psn_vblank_hz();
			for (unsigned i = 0; i < hz * 5; i++) { raw++; const uint32_t t = psn_ticks(raw); if (t < was || t > was + 1) jumps++; was = t; }
			if (was - start != 300) wrong++;
		}
		check("five seconds count 300 at each rate", !wrong); check("the count never jumps", !jumps); }
	printf("psnova_clock_test: %d checks, %d failed\n", n, fails);
	return fails != 0;
}
