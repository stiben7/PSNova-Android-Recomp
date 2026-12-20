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
void psn_vblank_rate(uint32_t *rate);       /* the screen rate a frame's vblanks are divided by: twice the Vita's at 120 fps */
uint32_t psn_sixtieths(uint32_t timer, uint32_t vblanks); /* a frame's vblanks as whole 60ths of a second */
uint32_t psn_ticks(uint32_t vblanks);       /* the vblanks since the start, as 60ths of a second */
uint32_t psn_shutter(uint32_t fps);         /* the frame rate the camera's longest exposure follows: 60 at most */
int psn_camera(int axis);                   /* the right stick's axis (-32767..32767) with the camera speed applied */
void psn_bloom(uint32_t *scene, uint32_t *bloom); /* the glow's two blend weights */
void psnova_frame(void);                    /* once a presented frame, and once before the game starts (display.c) */
#ifdef __cplusplus
}
#endif
#endif
