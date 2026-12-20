/* save_pic_shim.h - stands in for core/save_pic.c in the dialog and menu tests (included after savedlg_ui.cpp). */
#include <string.h>
/* save_pic.c needs the GPU and the player's files: here every save has no picture, and the cover is one colour */
extern "C" {
static int pic_holds, pic_covers;
void save_pic_hold(void) { pic_holds++; }
void save_pic_write(uint32_t) {}
void save_pic_remove(uint32_t) {}
int save_pic_load(uint32_t, uint8_t *) { return 0; }
int save_pic_cover(uint8_t *rgba) { pic_covers++; memset(rgba, 0x80, 4 * SAVE_PIC_W * SAVE_PIC_H); return 1; }
}
static int shim_swap;   /* (the one setting the feed reads) */
int settings_int(const char *key, int def) { return strcmp(key, "menu_swap_ab") ? def : shim_swap; }
void settings_set_int(const char *, int v) { shim_swap = v; }
