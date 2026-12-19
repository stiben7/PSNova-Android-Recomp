/*
 * RECOMP_CAPTURE=<frame>: record that presented frame's graphics (RECOMP_CAPTURE_FRAMES=n: n frames
 * from there, for state carried from one frame to the next) as a self-contained file
 * (capture_<frame>.vfc, or RECOMP_CAPTURE_FILE; RECOMP_CAPTURE_EXIT=1 ends the run there) that runtime/debug/gfxreplay.c plays back
 * through either backend in seconds, without booting the game.
 *
 * What is recorded is the gfx.h stream itself -- every begin_scene/draw/end_scene/present, as the
 * plain structs they are (guest addresses, no host pointers) -- plus the guest memory they read.
 * Rather than working out what each draw reads (programs, uniform buffers, vertex and index data,
 * textures, render targets: each with its own size rules), the capture snapshots all guest memory
 * in use (the images' segments and the heap) when the frame starts, then before every call
 * records exactly the pages that changed since the last record, by comparing against a shadow
 * copy. So a replay sees, at every draw, the same bytes the real draw saw.
 *
 * Guest memory is authoritative on the software path; on the GPU path every render target is
 * written back to it first, so render targets that earlier frames left behind are in the snapshot
 * too. In a window, F12 captures the next RECOMP_CAPTURE_FRAMES frames (default 3) on demand, to
 * captures/frame_<n>.vfc (or the current directory when there's no captures/).
 *
 * File: "VFCP", version; then records {u32 tag, u32 length, payload}:
 *   MEMP  u32 address, u32 raw length, zlib data   a run of pages
 *   SCEN  GfxTarget        DRAW  GfxDraw        ENDS  (empty)
 *   PRES  u32 base, width, height, pitch, format    DONE  (empty)
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <zlib.h>
#include <unistd.h>
#include <time.h>
#include <pthread.h>
#include "rt.h"
#include "hle.h"
#include "gfx.h"
#include "gfx_capture.h"

#define PAGE 4096u
static long want = -2;          /* the first frame to capture, -1 none */
static long nframes = 1;        /* how many */
static int requested;           /* by gfxcap_request, not the environment */
static long frame;              /* presents so far */
static FILE *out;
static int done;
typedef struct { uint32_t lo, hi; uint8_t *shadow; } Range;
static Range ranges[65]; static int nranges;
static uint64_t bytes_written;
static char capture_path[256];
#ifdef __ANDROID__
static char temporary_path[sizeof capture_path + sizeof ".part.XXXXXX"];
/* Raw captures synchronize every dirty GPU target and mirror guest memory.
 * Bound both the retained memory and the work in a single Android request. */
#define SHADOW_LIMIT (1024u << 20)
#define FILE_LIMIT (512u << 20)   /* (Vita Native: 192 MiB, 128 syncs, 8 s dropped Phantasy Star Nova's frames) */
#define RSS_GROWTH_LIMIT (3072ull << 20)
#define SYNC_LIMIT 4096u
#define TIME_LIMIT_SECONDS 120
#define RUN_LIMIT (1u << 20)
static unsigned sync_count;
static uint64_t start_rss, allocated_shadow;
static struct timespec started;

static uint64_t resident_bytes(void) {
	FILE *f = fopen("/proc/self/statm", "r");
	if (!f) return 0;
	unsigned long long pages;
	int fields = fscanf(f, "%*u %llu", &pages);
	fclose(f);
	long page_size = sysconf(_SC_PAGESIZE);
	return fields == 1 && page_size > 0 ? pages * (uint64_t)page_size : 0;
}
#else
#define RUN_LIMIT (16u << 20)
#endif
/* the game presents from its display-queue thread and draws from its render thread: every entry
 * point holds this (a present closing the file under a draw being recorded crashed Unit 13) */
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static uint32_t target_addr; static unsigned target_w, target_h;
static int target_initialized, target_triggered, target_armed, target_wait_f12;
static long target_after_frame;

static void target_init(void) {
	if (target_initialized) return;
	const char *e = getenv("RECOMP_CAPTURE_TARGET_ADDR");
	target_addr = e ? (uint32_t)strtoul(e, 0, 0) : 0;
	{ const char *wh = getenv("RECOMP_CAPTURE_TARGET_WH"); if (wh && sscanf(wh, "%ux%u", &target_w, &target_h) == 2) { if (!target_addr) target_addr = 1; } }   /* (Vita Native: any scene whose target is that size) */
	target_wait_f12 = getenv("RECOMP_CAPTURE_TARGET_F12") != 0;
	target_armed = !target_wait_f12;
	target_initialized = 1;
}

/* F12 (window.c): the next frames, whatever the game is doing -- the way to capture a screen no
 * scripted test reaches */
void gfxcap_request(void) {
	pthread_mutex_lock(&lock);
	if (out) { pthread_mutex_unlock(&lock); return; }   /* one at a time */
	target_init();
	if (target_addr && target_wait_f12) {
		const char *d = getenv("RECOMP_CAPTURE_TARGET_DELAY");
		target_after_frame = frame + (d && atol(d) > 0 ? atol(d) : 0);
		target_armed = 1;
		fprintf(stderr, "capture target armed (F12, RECOMP_CAPTURE_TARGET_ADDR=%#x, after frame %ld)\n", target_addr, target_after_frame);
		pthread_mutex_unlock(&lock);
		return;
	}
	const char *n = getenv("RECOMP_CAPTURE_FRAMES");
	nframes = n && atol(n) > 0 ? atol(n) : 3;
	want = frame + 1; done = 0; requested = 1;
	pthread_mutex_unlock(&lock);
}
/* Capture the current frame when a scene first renders over a requested guest address. Unlike F12,
 * this arms before gfxcap_scene records the scene, so a transient one-draw target is not missed. */
void gfxcap_target_scene(const GfxTarget *t) {
	target_init();
	if (!target_addr || !target_armed || target_triggered || frame < target_after_frame || !t->data) return;
	const uint64_t end = (uint64_t)t->data + (uint64_t)gfx_target_bpp(t) * t->stride * t->height;
	if (target_w ? (t->width != target_w || t->height != target_h) : (target_addr < t->data || target_addr >= end)) return;
	pthread_mutex_lock(&lock);
	if (!out) {
		target_triggered = 1;
		/* Games may begin the next frame's first scene before the display thread presents the
		 * previous one. Keep both presentation intervals so this scene's draws are recorded. */
		nframes = 2;
		want = frame;
		done = 0;
		requested = 1;
		fprintf(stderr, "capture requested (RECOMP_CAPTURE_TARGET_ADDR=%#x)\n", target_addr);
	}
	pthread_mutex_unlock(&lock);
}
static int capturing(void);
int gfxcap_active(void) { return capturing(); }   /* (gfx_gpu.c, under the renderer's lock: a GXM transfer keeps the CPU path while frames are captured, since the capture records guest memory. No capture lock: a few ints read, and the renderer's lock must not wait on this one) */
static int capturing(void) {
	if (want == -2 && !requested) {
		const char *e = getenv("RECOMP_CAPTURE"), *n = getenv("RECOMP_CAPTURE_FRAMES");
		want = e ? atol(e) : -1; if (n && atol(n) > 0) nframes = atol(n);
	}
	return want >= 0 && !done && frame >= want && frame < want + nframes;
}
static void close_capture(const char *error) {
	if (out) {
		if (fclose(out) && !error) error = "could not close the capture";
		out = 0;
	}
#ifdef __ANDROID__
	if (!error && rename(temporary_path, capture_path)) error = "could not publish the capture";
	if (error && *temporary_path) unlink(temporary_path);
	*temporary_path = 0;
	allocated_shadow = 0;
#endif
	if (error) {
		fprintf(stderr, "capture: stopped at frame %ld (%.1f MiB): %s\n",
		        frame, bytes_written / 1048576.0, error);
	} else {
		fprintf(stderr, "capture: done, %.1f MB\n", bytes_written / 1048576.0);
	}
	for (int i = 0; i < nranges; i++) free(ranges[i].shadow);
	nranges = 0;
	done = 1;
	if (!error && getenv("RECOMP_CAPTURE_EXIT")) _exit(0);
}

static void record(const char *tag, const void *p, uint32_t len) {
	if (!out) return;
#ifdef __ANDROID__
	if (bytes_written + 8 + len > FILE_LIMIT) { close_capture("file size limit"); return; }
#endif
	if (fwrite(tag, 1, 4, out) != 4 || fwrite(&len, 4, 1, out) != 1 ||
	    (len && fwrite(p, 1, len, out) != len)) {
		close_capture("could not write the capture");
		return;
	}
	bytes_written += 8 + len;
}
static void write_run(uint32_t addr, uint32_t len) {
	uLongf clen = compressBound(len);
	uint8_t *buf = malloc(8 + clen);
	if (!buf) { close_capture("could not allocate compression buffer"); return; }
	memcpy(buf, &addr, 4); memcpy(buf + 4, &len, 4);
	if (compress2(buf + 8, &clen, G(addr), len, 1) == Z_OK)
		record("MEMP", buf, (uint32_t)(8 + clen));
	else
		close_capture("could not compress guest memory");
	free(buf);
}
/* every page that differs from the shadow (all of them, the first time: the shadow starts zeroed,
 * so all-zero pages cost nothing) is written as runs, and the shadow updated */
static void sync_memory(void) {
	uint32_t lo[65], hi[65];
	int n = guest_mem_ranges(lo, hi, 65);
#ifdef __ANDROID__
	uint64_t shadow_bytes = 0;
	for (int i = 0; i < n; i++)
		shadow_bytes += (((uint64_t)hi[i] + PAGE - 1u) & ~(uint64_t)(PAGE - 1u)) - (lo[i] & ~(PAGE - 1u));
	if (shadow_bytes > SHADOW_LIMIT) {
		fprintf(stderr, "capture: guest memory ranges cover %.1f MiB\n", shadow_bytes / 1048576.0);
		close_capture("guest memory shadow limit");
		return;
	}
	struct timespec now;
	if (clock_gettime(CLOCK_MONOTONIC, &now) == 0 &&
	    started.tv_sec && now.tv_sec - started.tv_sec >= TIME_LIMIT_SECONDS) {
		close_capture("capture time limit");
		return;
	}
	uint64_t rss = resident_bytes();
	if (start_rss && rss > start_rss + RSS_GROWTH_LIMIT) {
		close_capture("process memory growth limit");
		return;
	}
	if (sync_count++ >= SYNC_LIMIT) { close_capture("GPU synchronization limit"); return; }
#endif
	gfx_sync_to_guest();   /* include targets the GPU left behind in guest memory */
	for (int i = 0; i < n; i++) {
		uint32_t l = lo[i] & ~(PAGE - 1), h = (hi[i] + PAGE - 1) & ~(PAGE - 1);
		Range *r = 0;
		for (int k = 0; k < nranges; k++) if (ranges[k].lo == l) r = &ranges[k];
		if (!r) { if (nranges >= 65) continue; r = &ranges[nranges++]; r->lo = l; r->hi = l; r->shadow = 0; }
		if (h > r->hi) {   /* the heap grew: new pages start as zero in the shadow */
#ifdef __ANDROID__
			if (allocated_shadow + h - r->hi > SHADOW_LIMIT) {
				close_capture("guest memory shadow limit");
				return;
			}
			allocated_shadow += h - r->hi;
#endif
			int growing = r->shadow != 0;
			uint8_t *shadow = growing ? realloc(r->shadow, h - r->lo) : calloc(1, h - r->lo);
			if (!shadow) { close_capture("could not allocate guest memory shadow"); return; }
			if (growing) memset(shadow + (r->hi - r->lo), 0, h - r->hi);
			r->shadow = shadow;
			r->hi = h;
		}
		uint32_t run = 0, run_start = 0;
		for (uint32_t a = r->lo; a < r->hi; a += PAGE) {
			uint8_t *sh = r->shadow + (a - r->lo);
			int changed = memcmp(sh, G(a), PAGE) != 0;
			if (changed) { memcpy(sh, G(a), PAGE); if (!run) run_start = a; run += PAGE; }
			if ((!changed || run >= RUN_LIMIT) && run) {
				write_run(run_start, run);
				if (!out) return;
				run = 0;
			}
		}
		if (run) {
			write_run(run_start, run);
			if (!out) return;
		}
	}
}
static void begin_if_needed(void) {
	if (out) return;
	const char *e = getenv("RECOMP_CAPTURE_FILE");
	int length;
	if (e && !requested) length = snprintf(capture_path, sizeof capture_path, "%s", e);
	else if (!access("captures", F_OK))
		length = snprintf(capture_path, sizeof capture_path, "captures/frame_%ld.vfc", want);
	else length = snprintf(capture_path, sizeof capture_path, "capture_%ld.vfc", want);
	bytes_written = 0;
	if (length < 0 || (size_t)length >= sizeof capture_path) {
		close_capture("capture path too long");
		return;
	}
#ifdef __ANDROID__
	snprintf(temporary_path, sizeof temporary_path, "%s.part.XXXXXX", capture_path);
	int fd = mkstemp(temporary_path);
	if (fd < 0) {
		*temporary_path = 0;
		close_capture("could not open the capture");
		return;
	}
	out = fdopen(fd, "wb");
	if (!out) { close(fd); close_capture("could not open the capture stream"); return; }
#else
	out = fopen(capture_path, "wb");
	if (!out) { close_capture("could not open the capture"); return; }
#endif
	uint32_t version = 1;
	if (fwrite("VFCP", 1, 4, out) != 4 || fwrite(&version, 4, 1, out) != 1) {
		close_capture("could not write the capture header");
		return;
	}
	bytes_written = 8;
#ifdef __ANDROID__
	nframes = 1;
	sync_count = 0;
	start_rss = resident_bytes();
	started.tv_sec = 0;
	clock_gettime(CLOCK_MONOTONIC, &started);
#endif
	fprintf(stderr, "capture: frame %ld -> %s\n", want, capture_path);
}

void gfxcap_scene(const GfxTarget *t) {
	if (want == -1) return;   /* the common case, without the lock */
	pthread_mutex_lock(&lock);
	if (capturing()) { begin_if_needed(); if (out) { sync_memory(); record("SCEN", t, sizeof *t); } }
	pthread_mutex_unlock(&lock);
}
void gfxcap_draw(const GfxDraw *d) {
	if (want == -1) return;
	pthread_mutex_lock(&lock);
	if (capturing() && out) { sync_memory(); record("DRAW", d, sizeof *d); }
	pthread_mutex_unlock(&lock);
}
void gfxcap_end_scene(void) {
	if (want == -1) return;
	pthread_mutex_lock(&lock);
	if (capturing() && out) record("ENDS", 0, 0);
	pthread_mutex_unlock(&lock);
}
void gfxcap_present(uint32_t base, uint32_t width, uint32_t height, uint32_t pitch, uint32_t format) {
	pthread_mutex_lock(&lock);
	if (capturing()) {
		begin_if_needed();
		if (out) {
			sync_memory();
			uint32_t p[5] = {base, width, height, pitch, format};
			record("PRES", p, sizeof p);
		}
		if (out && frame + 1 < want + nframes) { frame++; pthread_mutex_unlock(&lock); return; }   /* more frames to go */
		if (out) {
			record("DONE", 0, 0);
			if (out) close_capture(0);
		}
		done = 1;
	}
	frame++;
	pthread_mutex_unlock(&lock);
}
