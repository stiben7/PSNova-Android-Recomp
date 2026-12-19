/* psnova.h - Phantasy Star Nova's own switches (psnova.c). The psn_* functions are called from the game's translated code,
 * where app/src/main/assets/build/patch_game.py put them. */
#ifndef PSNOVA_H
#define PSNOVA_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
unsigned psn_fps(void);                     /* the frame manager's target: 30, 60 or 120 */
unsigned psn_vblank_hz(void);               /* the vblank grid its limiter counts on: 60, or 120 at 120 fps */
int psn_camera(int axis);                   /* the right stick's axis (-32767..32767) with the camera speed applied */
void psn_bloom(uint32_t *scene, uint32_t *bloom); /* the glow's two blend weights */
void psnova_frame(void);                    /* once a presented frame, and once before the game starts (display.c) */
#ifdef __cplusplus
}
#endif
#endif
