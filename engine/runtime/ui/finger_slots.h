/* A touchscreen's fingers as the game's panel sees them (window.c; tests/finger_slots_test.c). Two threads use a set, so the
 * caller holds a lock. Times are nanoseconds on one clock.
 *
 * A tap can start and end between two of the game's looks at the panel (a quick one in a slow frame), and was never seen: a
 * finger that lifts unseen stays until the game has looked once. After FINGER_KEEP_NS it is too old to count. */
#ifndef FINGER_SLOTS_H
#define FINGER_SLOTS_H
#include <stdint.h>
enum { ST_FINGERS = 6 };   /* the front panel's own limit */
#define FINGER_KEEP_NS 150000000ull
typedef struct { uint64_t id, at_ns, lift_ns; int down, port, x, y, seen, lift; } FingerSlot;
/* the slot that holds finger `id` (one that lifted is no longer it: the id may come back for the next finger); -1: none */
static inline int finger_find(const FingerSlot *s, uint64_t id) {
	for (int i = 0; i < ST_FINGERS; i++) if (s[i].down && !s[i].lift && s[i].id == id) return i;
	return -1;
}
static inline int finger_land(FingerSlot *s, uint64_t id, int port, int x, int y, uint64_t at_ns) {   /* -1: all taken */
	for (int i = 0; i < ST_FINGERS; i++) if (!s[i].down) { s[i] = (FingerSlot){.id = id, .at_ns = at_ns, .down = 1, .port = port, .x = x, .y = y}; return i; }
	return -1;
}
static inline void finger_lift(FingerSlot *f, int cancelled, uint64_t now_ns) {
	if (f->seen || cancelled) f->down = 0;
	else { f->lift = 1; f->lift_ns = now_ns; }
}
/* the game looks at slot f: 1 if it is a contact now. *first: it had not seen this finger before */
static inline int finger_look(FingerSlot *f, uint64_t now_ns, int *first) {
	*first = 0;
	if (!f->down) return 0;
	const int show = !f->lift || now_ns - f->lift_ns < FINGER_KEEP_NS;
	*first = show && !f->seen; f->seen = 1;
	if (f->lift) f->lift = f->down = 0;
	return show;
}
static inline void finger_clear(FingerSlot *s) { for (int i = 0; i < ST_FINGERS; i++) s[i].down = s[i].lift = 0; }
#endif
