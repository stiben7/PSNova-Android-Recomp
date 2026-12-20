/* save_pic.h - the picture kept beside a save and shown in the save list (save_pic.c). */
#ifndef RECOMP_SAVE_PIC_H
#define RECOMP_SAVE_PIC_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
enum { SAVE_PIC_W = 384, SAVE_PIC_H = 216 };
void save_pic_hold(void);          /* the save dialog opens: keep the picture the game shows now */
void save_pic_write(uint32_t id);  /* slot id was saved: the held picture, or the one on screen, becomes the slot's */
void save_pic_remove(uint32_t id);
/* the slot's picture as SAVE_PIC_W * SAVE_PIC_H RGBA pixels, 0 when it has none */
int save_pic_load(uint32_t id, uint8_t *rgba);
/* the game's own cover, from the player's files, for a save without a picture */
int save_pic_cover(uint8_t *rgba);
#ifdef __cplusplus
}
#endif
#endif
