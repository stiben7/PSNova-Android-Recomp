"""Connect the translated game to the app's live settings (engine/runtime/core/psnova.c).

Runs after the game's code is generated and before it is compiled. It adds a few calls at known places of
version 1.05. Each place is checked against the original instruction first, so another version is never patched.
No game code is stored here.
"""

import argparse
from pathlib import Path

# address: (the original instruction there, the code that runs right after it)
PATCHES = {
    # The frame manager is created with a target of 30 frames a second.
    0x8178c5f2: ("movs r1, #0x1e", "c->r[1] = psn_fps();"),
    # The limiter waits 60 / target vblanks for each frame.
    0x81a246c2: ("movs r0, #0x3c", "c->r[0] = psn_vblank_hz();"),
    # A frame's length: the vblanks it took, at most 60 / 15 of them, over the screen's 59.94 a second. At 120 fps the
    # vblanks come twice as often, so the limit and the rate are twice as high. Two copies: with and without the limiter.
    0x81a2471c: ("movs r0, #0x3c", "c->r[0] = psn_vblank_hz();"),
    0x81a247ba: ("movs r0, #0x3c", "c->r[0] = psn_vblank_hz();"),
    0x81a2475e: ("vldr s1, [r0]", "psn_vblank_rate(&c->vfp.s[1]);"),
    0x81a247fc: ("vldr s0, [r0]", "psn_vblank_rate(&c->vfp.s[0]);"),
    # The same length as a whole number of 60ths of a second, for the code that counts in those.
    0x81a24738: ("strh.w r7, [r0, #0x8c]", "WR16(c->r[0] + 0x8cu, psn_sixtieths(c->r[9], c->r[7]));"),
    0x81a247d6: ("strh.w r6, [r0, #0x8c]", "WR16(c->r[0] + 0x8cu, psn_sixtieths(c->r[4], c->r[6]));"),
    # The vblanks since the start. A held button repeats by this count, so menus moved twice as fast at 120 fps.
    0x81a24790: ("ldr r0, [r0]", "c->r[0] = psn_ticks(c->r[0]);"),
    # The camera's shutter stays open at most one frame. At 120 fps that would make the picture darker.
    0x82092d0a: ("ldr.w r2, [r1, #0xcc]", "c->r[2] = psn_shutter(c->r[2]);"),
    0x8209920c: ("ldr.w r1, [r0, #0xcc]", "c->r[1] = psn_shutter(c->r[1]);"),
    0x82099540: ("ldr.w r1, [r0, #0xcc]", "c->r[1] = psn_shutter(c->r[1]);"),
    # The right stick, X and Y, before the game limits them to 16 bits.
    0x81b1cc42: ("rsb lr, lr, r0, asr #6", "c->r[14] = (uint32_t)psn_camera((int32_t)c->r[14]);"),
    0x81b1cc74: ("rsb r3, r3, r0, asr #6", "c->r[3] = (uint32_t)psn_camera((int32_t)c->r[3]);"),
    # The blend weights of the picture and its glow.
    0x81a7f61e: ("vldr s1, [r0, #4]", "psn_bloom(&c->vfp.s[0], &c->vfp.s[1]);"),
}
DECLARE = ("extern unsigned psn_fps(void); extern unsigned psn_vblank_hz(void); "
           "extern void psn_vblank_rate(uint32_t *rate); extern uint32_t psn_sixtieths(uint32_t timer, uint32_t vblanks); "
           "extern uint32_t psn_shutter(uint32_t fps); extern uint32_t psn_ticks(uint32_t vblanks); "
           "extern int psn_camera(int axis); extern void psn_bloom(uint32_t *scene, uint32_t *bloom);\n")


def patch(source):
    left = dict(PATCHES)
    changed = {}
    for path in sorted(source.glob("game_part*.c")):
        text = path.read_text(encoding="utf-8")
        found = [address for address in left if f"\nL_{address:x}: /*" in text]
        for address in found:
            original, code = left.pop(address)
            start = text.index(f"\nL_{address:x}: /*") + 1
            line_end = text.index("\n", start)
            if text[start:line_end] != f"L_{address:x}: /* {original} */":
                raise ValueError(f"Unexpected code at {address:x}. This app needs version 1.05 of the game.")
            end = text.index("\nL_", line_end) + 1
            text = f"{text[:end]}\t{{ {code} }}\n{text[end:]}"
        if found:
            # The declarations use uint32_t, so they follow the last include at the top.
            head = text.index("\nL_")
            last = text.rfind("#include ", 0, head)
            at = text.index("\n", last) + 1 if last >= 0 else 0
            changed[path] = text[:at] + DECLARE + text[at:]
    if left:
        missing = ", ".join(f"{address:x}" for address in left)
        raise ValueError(f"Code not found at {missing}. This app needs version 1.05 of the game.")
    for path, text in changed.items():
        path.write_text(text, encoding="utf-8")
    return len(PATCHES)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="The folder with the generated game_part files")
    print(f"Connected {patch(parser.parse_args().source)} settings to the game")
