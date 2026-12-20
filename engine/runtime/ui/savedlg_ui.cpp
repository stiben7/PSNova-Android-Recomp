/* savedlg_ui.cpp -- the save-data dialog's UI: the game's save / load / delete list, a yes/no question,
 * or a card the game closes itself (Saving..., a progress bar) -- over the picture while the game waits on it,
 * the game running underneath (it polls the dialog every frame; nothing pauses). The pad: up/down (left/right
 * on a question), Cross to choose, Circle to go back; the keyboard: arrows, Enter or Space, Escape or
 * Backspace; the mouse: hover and click. window.c hands this the keys and the pad while overlay_dialog_active.
 * SAVE-DLG-01: the pad's buttons and stick arrive as ImGui keys through savedlg_ui_gamepad_* (fed by
 * overlay_process_event from the pad events routed to the overlay), NOT through ImGui's SDL3 backend -- that
 * backend polls only the gamepads it opened itself, and its list goes stale when a controller connects after
 * the overlay's first frame (Nativ routes GAMEPAD_ADDED to the overlay only while the menu or a dialog is up),
 * so the dialog used to be blind to the controller while the game's own pad worked.
 */
#include "savedlg_ui.h"
#include "imgui.h"
#include "imgui_internal.h"
#include "save_pic.h"
extern "C" {
#include "settings.h"
}
#include "ui_theme.h"
#include "savedlg.h"
#include <SDL3/SDL_gamepad.h>
#include <cfloat>
#include <cmath>
#include <cstdio>

/* the pictures beside the saves: a few textures, used again and again. The visible rows ask for theirs each frame; a row
 * whose save has no picture shows the game's cover. */
struct SavePic { ImTextureData tex; int seq = -1; uint32_t id = 0; int used = -1, has = 0; };
static const uint32_t PIC_COVER = 0xffffffffu;
static SavePic *g_pics[9];
static SavePic *save_pic(uint32_t id, int seq) {
	const int frame = ImGui::GetFrameCount(); SavePic *best = nullptr;
	if (id == PIC_COVER) seq = 0;   /* (the same for every dialog) */
	for (SavePic *&p : g_pics) {
		if (!p) { if (!best) { p = new SavePic; best = p; } break; }
		if (p->id == id && p->seq == seq) { p->used = frame; return p->has ? p : nullptr; }
		if (p->used < frame - 1 && p->id != PIC_COVER && (!best || p->used < best->used)) best = p;
	}
	if (!best) return nullptr;
	ImTextureData &t = best->tex;
	if (t.Status == ImTextureStatus_Destroyed) { t.Create(ImTextureFormat_RGBA32, SAVE_PIC_W, SAVE_PIC_H); t.UseColors = true; t.Status = ImTextureStatus_WantCreate; ImGui::RegisterUserTexture(&t); }
	best->id = id; best->seq = seq; best->used = frame;
	uint8_t *px = (uint8_t *)t.GetPixels();
	best->has = id == PIC_COVER ? save_pic_cover(px) : save_pic_load(id, px);
	if (best->has) ImTextureDataQueueUpload(&t, 0, 0, SAVE_PIC_W, SAVE_PIC_H);
	return best->has ? best : nullptr;
}

static int g_sd_seq = -1, g_sd_sel; static bool g_sd_armed;

static const ImGuiKey K_UP[] = {ImGuiKey_UpArrow, ImGuiKey_W, ImGuiKey_GamepadDpadUp, ImGuiKey_GamepadLStickUp};
static const ImGuiKey K_DOWN[] = {ImGuiKey_DownArrow, ImGuiKey_S, ImGuiKey_GamepadDpadDown, ImGuiKey_GamepadLStickDown};
static const ImGuiKey K_SIDE[] = {ImGuiKey_LeftArrow, ImGuiKey_RightArrow, ImGuiKey_A, ImGuiKey_D, ImGuiKey_GamepadDpadLeft, ImGuiKey_GamepadDpadRight, ImGuiKey_GamepadLStickLeft, ImGuiKey_GamepadLStickRight};
static const ImGuiKey K_OK[] = {ImGuiKey_Enter, ImGuiKey_KeypadEnter, ImGuiKey_Space, ImGuiKey_GamepadFaceDown};
static const ImGuiKey K_BACK[] = {ImGuiKey_Escape, ImGuiKey_Backspace, ImGuiKey_GamepadFaceRight};
template <size_t N> static bool keys_pressed(const ImGuiKey (&k)[N]) { for (ImGuiKey x : k) if (ImGui::IsKeyPressed(x, true)) return true; return false; }
template <size_t N> static bool keys_down(const ImGuiKey (&k)[N]) { for (ImGuiKey x : k) if (ImGui::IsKeyDown(x)) return true; return false; }
void savedlg_ui_build(float w, float hgt) {
	SaveDlgView v; const int kind = savedlg_view(&v);
	if (kind == SAVEDLG_NONE) { savedlg_release(); g_sd_seq = -1; return; }
	if (v.seq != g_sd_seq) { g_sd_seq = v.seq; g_sd_sel = kind == SAVEDLG_LIST ? v.focus : 0; g_sd_armed = false; }
	/* a key already down as the step appeared (the press that asked the game to save) answers nothing */
	if (!g_sd_armed && !keys_down(K_OK) && !keys_down(K_BACK)) g_sd_armed = true;
	const bool ok = g_sd_armed && keys_pressed(K_OK), back = g_sd_armed && keys_pressed(K_BACK);
	int answer = 0; bool answered = false, moved = false;
	/* (SAVEDLG-TOUCH) one unit for every size here: the overlay's font size over the 15 px the dialog was laid out at.
	 * The font already follows the window (ui_scale.h: 720 lines = 1, 1600 lines = 2.2), so the box, its rows and its
	 * buttons keep the text's proportions at any size. It was a fixed 1 or 2 (a window >= 1400 wide) applied on top of
	 * that scale as a window font scale: at 2560x1600 (a tablet) the text grew 4.4x while the box only doubled. */
	const float s = ImGui::GetFontSize() / 15.0f, em = ImGui::GetFontSize();
	ImGui::GetBackgroundDrawList()->AddRectFilled(ImVec2(0, 0), ImVec2(w, hgt), ui::u32(ui::bg, 0.45f));
	ImGui::SetNextWindowPos(ImVec2(w * 0.5f, hgt * 0.5f), ImGuiCond_Always, ImVec2(0.5f, 0.5f));
	ImGui::SetNextWindowSize(ImVec2(fminf(w - 32, (kind == SAVEDLG_LIST ? 760 : 480) * s), 0), ImGuiCond_Always);   /* (height 0: fitted every frame) */
	ImGui::PushStyleColor(ImGuiCol_WindowBg, ui::surface); ImGui::SetNextWindowBgAlpha(0.97f);
	ImGui::PushStyleVar(ImGuiStyleVar_WindowRounding, 18 * s);
	ImGui::Begin("##savedlg", nullptr, ImGuiWindowFlags_NoTitleBar | ImGuiWindowFlags_NoResize | ImGuiWindowFlags_NoMove | ImGuiWindowFlags_NoCollapse | ImGuiWindowFlags_NoSavedSettings | ImGuiWindowFlags_NoFocusOnAppearing | ImGuiWindowFlags_NoNav);
	ImGui::PopStyleVar(); ImGui::PopStyleColor();
	const bool pointing = ImGui::GetIO().MouseDelta.x || ImGui::GetIO().MouseDelta.y;
	static const char *const heads[4] = {"Saved data", "Save game", "Load game", "Delete a save"};
	const char *head = heads[v.disp >= 1 && v.disp <= 3 ? v.disp : 0];
	if (kind == SAVEDLG_LIST) {
		ui::heading(head, em * 1.45f);
		ui::muted_wrapped(v.disp == 1 ? "Choose where to save." : v.disp == 2 ? "Choose a save to load." : v.disp == 3 ? "Choose a save to delete." : "Choose a save.");
		ImGui::Dummy(ImVec2(0, em * 0.2f));
		if (g_sd_armed && v.nrows) {
			if (keys_pressed(K_UP) && g_sd_sel > 0) { g_sd_sel--; moved = true; }
			if (keys_pressed(K_DOWN) && g_sd_sel < v.nrows - 1) { g_sd_sel++; moved = true; }
		}
		if (g_sd_sel >= v.nrows) g_sd_sel = v.nrows ? v.nrows - 1 : 0;
		if (!v.nrows) ImGui::TextDisabled("There is no saved data.");
		else {
			const float lh = ImGui::GetTextLineHeight(), gap = 10 * s, rowh = 3 * lh + 46 * s, step = rowh + gap;
			const float room = hgt * 0.92f - 13 * em, want = step * (float)v.nrows;   /* (as many as fit, the next one showing: the list goes on) */
			ImGui::PushStyleVar(ImGuiStyleVar_ItemSpacing, ImVec2(0, gap));
			ImGui::BeginChild("rows", ImVec2(0, fmaxf(step, fminf(want, room))), 0, ImGuiWindowFlags_NoNav);
			for (int i = 0; i < v.nrows; i++) {
				const SaveDlgRow &r = v.rows[i]; const bool sel = i == g_sd_sel;
				ImGui::PushID(i);
				const ImVec2 p = ImGui::GetCursorScreenPos(); const float rw = ImGui::GetContentRegionAvail().x - 2 * s, pad = 16 * s, round = 14 * s;
				if (ImGui::InvisibleButton("##row", ImVec2(rw, rowh))) { answer = i; answered = true; }
				const bool press = ImGui::IsItemActive();
				if (ImGui::IsItemHovered() && pointing) g_sd_sel = i;
				if (moved && sel) ImGui::SetScrollHereY(0.5f);
				ImDrawList *dl = ImGui::GetWindowDrawList();
				const ImVec2 q(p.x + rw, p.y + rowh);
				dl->AddRectFilled(p, q, press ? ui::u32(ui::active) : ui::u32(ui::card), round);
				if (sel) dl->AddRectFilled(p, q, ui::u32(ui::accent, 0.12f), round);
				dl->AddRect(p, q, sel ? ui::u32(ui::accent) : ui::u32(ui::border, 0.7f), round, sel ? 2.2f * s : 1.0f * s);
				/* the slot's number, or a plus on an empty one */
				const float edge = 8 * s, ph = rowh - 2 * edge, badge = ph * SAVE_PIC_W / SAVE_PIC_H, pr = 9 * s;
				const ImVec2 a(p.x + edge, p.y + edge), b(a.x + badge, a.y + ph), c((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f);
				dl->AddRectFilled(a, b, r.exists ? ui::u32(ui::accent, 0.14f) : ui::u32(ui::muted, 0.10f), pr);
				if (r.exists) {
					SavePic *pic = ImGui::IsItemVisible() ? save_pic(r.id, v.seq) : nullptr;
					if (!pic && ImGui::IsItemVisible()) pic = save_pic(PIC_COVER, 0);
					if (pic) dl->AddImageRounded(pic->tex.GetTexRef(), a, b, ImVec2(0, 0), ImVec2(1, 1), IM_COL32_WHITE, pr);
					char n[12]; snprintf(n, sizeof n, "%d", i + 1); const ImVec2 ns = ImGui::CalcTextSize(n);
					const float cw = fmaxf(ns.x + 12 * s, lh + 4 * s), chh = lh + 4 * s;
					dl->AddRectFilled(a, ImVec2(a.x + cw, a.y + chh), ui::u32(ui::bg, 0.78f), pr, ImDrawFlags_RoundCornersTopLeft | ImDrawFlags_RoundCornersBottomRight);
					dl->AddText(ImVec2(a.x + (cw - ns.x) * 0.5f, a.y + 2 * s), ui::u32(ui::accent), n);
					dl->AddRect(a, b, ui::u32(ui::border, 0.8f), pr, 1.0f * s);
				} else {
					dl->AddLine(ImVec2(c.x - 8 * s, c.y), ImVec2(c.x + 8 * s, c.y), ui::u32(ui::muted), 2.5f * s); dl->AddLine(ImVec2(c.x, c.y - 8 * s), ImVec2(c.x, c.y + 8 * s), ui::u32(ui::muted), 2.5f * s);
				}
				const float tx = b.x + pad, right = q.x - pad; float x2 = right;
				if (r.exists && r.date[0]) {
					const float dw = ImGui::CalcTextSize(r.date).x; x2 = right - dw - pad;
					dl->AddText(ImVec2(right - dw, p.y + pad), ui::u32(ui::muted), r.date);
				}
				const float block = r.exists ? lh + (r.sub[0] ? lh + 4 * s : 0) + (r.detail[0] ? lh + 4 * s : 0) : 2 * lh + 4 * s; float ty = p.y + (rowh - block) * 0.5f;
				dl->PushClipRect(ImVec2(tx, p.y), ImVec2(x2, q.y), true);
				dl->AddText(ImVec2(tx, ty), ui::u32(ui::text), r.title[0] ? r.title : r.exists ? "Saved game" : "New save"); ty += lh + 4 * s;
				dl->PopClipRect();
				dl->PushClipRect(ImVec2(tx, p.y), ImVec2(right, q.y), true);
				if (!r.exists) dl->AddText(ImVec2(tx, ty), ui::u32(ui::muted), "Empty slot");
				else {
					if (r.sub[0]) { dl->AddText(ImVec2(tx, ty), ui::u32(ui::accent), r.sub); ty += lh + 4 * s; }
					if (r.detail[0]) dl->AddText(ImVec2(tx, ty), ui::u32(ui::muted), r.detail);
				}
				dl->PopClipRect();
				ImGui::PopID();
			}
			ui::touch_scroll();
			ImGui::EndChild();
			ImGui::PopStyleVar();
		}
		if (ok && v.nrows) { answer = g_sd_sel; answered = true; }
		ImGui::Dummy(ImVec2(0, em * 0.1f));
		if (ImGui::Button("Back", ImVec2(130 * s, 0)) || back) { answer = SAVEDLG_CANCEL; answered = true; }
		ImGui::SameLine(0, em); ImGui::AlignTextToFramePadding(); ImGui::TextDisabled("Tap a save, or use the D-pad");
	} else if (kind == SAVEDLG_YESNO) {
		ui::heading(head, em * 1.45f);
		ImGui::PushTextWrapPos(0); ImGui::TextUnformatted(v.msg[0] ? v.msg : "Continue?"); ImGui::PopTextWrapPos();
		ImGui::Dummy(ImVec2(0, em * 0.5f));
		if (g_sd_armed && (keys_pressed(K_SIDE) || keys_pressed(K_UP) || keys_pressed(K_DOWN))) g_sd_sel ^= 1;
		static const char *const names[2] = {"Yes", "No"};
		const float gap = ImGui::GetStyle().ItemSpacing.x, bw = (ImGui::GetContentRegionAvail().x - gap) * 0.5f;
		for (int b = 0; b < 2; b++) {
			if (b) ImGui::SameLine();
			const ImVec2 size(bw, 50 * s);
			if (g_sd_sel == b ? ui::primary_button(names[b], size) : ImGui::Button(names[b], size)) { answer = b ? SAVEDLG_NO : SAVEDLG_YES; answered = true; }
			if (ImGui::IsItemHovered() && pointing) g_sd_sel = b;
		}
		if (ok) { answer = g_sd_sel ? SAVEDLG_NO : SAVEDLG_YES; answered = true; }
		if (back) { answer = SAVEDLG_CANCEL; answered = true; }
	} else {   /* SAVEDLG_WAIT: the game closes it */
		const ImVec2 p = ImGui::GetCursorScreenPos(); const float rad = 13 * s, a = (float)fmod(ImGui::GetTime() * 5.0, 6.2831853);
		ImDrawList *dl = ImGui::GetWindowDrawList(); const ImVec2 c(p.x + rad + 2 * s, p.y + rad + 2 * s);
		dl->AddCircle(c, rad, ui::u32(ui::accent, 0.18f), 0, 3.5f * s);
		dl->PathArcTo(c, rad, a, a + 1.9f); dl->PathStroke(ui::u32(ui::accent), 3.5f * s);
		ImGui::Dummy(ImVec2(2 * rad + 4 * s, 2 * rad + 4 * s)); ImGui::SameLine(0, em * 0.9f);
		ImGui::SetCursorPosY(ImGui::GetCursorPosY() + fmaxf(0, rad + 2 * s - ImGui::GetTextLineHeight() * 0.5f));
		ImGui::PushTextWrapPos(0); ImGui::TextUnformatted(v.msg[0] ? v.msg : "Please wait..."); ImGui::PopTextWrapPos();
		if (v.percent >= 0) { ImGui::PushStyleColor(ImGuiCol_PlotHistogram, ui::accent); ImGui::ProgressBar(v.percent / 100.0f, ImVec2(-1, 10 * s), ""); ImGui::PopStyleColor(); }
	}
	ImGui::End();
	const int seq = v.seq;
	savedlg_release();   /* (before answering: savedlg_answer takes the same lock) */
	if (answered) savedlg_answer(seq, answer);
}

extern "C" {

/* every feed sets ImGuiBackendFlags_HasGamepad: ImGui clears every gamepad key each frame while the flag is
 * unset (imgui.cpp UpdateKeyboardInputs: "Clear gamepad data if disabled"), and the SDL3 backend sets it only
 * when it has gamepads of its own open -- a controller that connected after the overlay's first frame never
 * gets there (its list goes stale), which is exactly how the save dialog came to ignore the pad (SAVE-DLG-01) */
static void sdlg_gamepad_mark(void) {
	ImGuiIO &io = ImGui::GetIO();
	io.BackendFlags |= ImGuiBackendFlags_HasGamepad;
}

/* (U12c) the host's one pad feed for every ImGui surface (the full menu too, not just this dialog): every SDL
 * button and axis to its ImGui key. The SDL3 backend is in manual mode with no pads (overlay.cpp), so these
 * events are the only source of ImGui's gamepad keys. */
int menu_swap_ab(void) { return settings_int("menu_swap_ab", 0) != 0; }
void savedlg_ui_gamepad_button(int sdl_button, int down) {
	if (!ImGui::GetCurrentContext()) return;
	sdlg_gamepad_mark();
	/* (menu_swap_ab) the app's own menus and dialogs take Circle as choose and Cross as back, as this game does. A button
	 * let go releases the key it pressed, also when the setting changed in between. The game never gets this feed. */
	static bool swapped[2];
	if (sdl_button == SDL_GAMEPAD_BUTTON_SOUTH || sdl_button == SDL_GAMEPAD_BUTTON_EAST) {
		bool &was = swapped[sdl_button == SDL_GAMEPAD_BUTTON_EAST];
		if (down) was = menu_swap_ab();
		if (was) sdl_button = sdl_button == SDL_GAMEPAD_BUTTON_SOUTH ? SDL_GAMEPAD_BUTTON_EAST : SDL_GAMEPAD_BUTTON_SOUTH;
	}
	ImGuiKey k;
	switch (sdl_button) {
		case SDL_GAMEPAD_BUTTON_SOUTH: k = ImGuiKey_GamepadFaceDown; break;   /* Cross: the dialog's K_OK, nav activate */
		case SDL_GAMEPAD_BUTTON_EAST: k = ImGuiKey_GamepadFaceRight; break;   /* Circle: K_BACK, nav cancel */
		case SDL_GAMEPAD_BUTTON_NORTH: k = ImGuiKey_GamepadFaceUp; break;     /* Triangle: nav text input */
		case SDL_GAMEPAD_BUTTON_WEST: k = ImGuiKey_GamepadFaceLeft; break;    /* Square: nav menu */
		case SDL_GAMEPAD_BUTTON_DPAD_UP: k = ImGuiKey_GamepadDpadUp; break;
		case SDL_GAMEPAD_BUTTON_DPAD_DOWN: k = ImGuiKey_GamepadDpadDown; break;
		case SDL_GAMEPAD_BUTTON_DPAD_LEFT: k = ImGuiKey_GamepadDpadLeft; break;
		case SDL_GAMEPAD_BUTTON_DPAD_RIGHT: k = ImGuiKey_GamepadDpadRight; break;
		case SDL_GAMEPAD_BUTTON_LEFT_SHOULDER: k = ImGuiKey_GamepadL1; break;  /* the menu's page step */
		case SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER: k = ImGuiKey_GamepadR1; break;
		case SDL_GAMEPAD_BUTTON_START: k = ImGuiKey_GamepadStart; break;
		case SDL_GAMEPAD_BUTTON_BACK: k = ImGuiKey_GamepadBack; break;
		case SDL_GAMEPAD_BUTTON_LEFT_STICK: k = ImGuiKey_GamepadL3; break;
		case SDL_GAMEPAD_BUTTON_RIGHT_STICK: k = ImGuiKey_GamepadR3; break;
		default: return;
	}
	ImGui::GetIO().AddKeyEvent(k, down != 0);
}

void savedlg_ui_gamepad_axis(int sdl_axis, int value) {
	if (!ImGui::GetCurrentContext()) return;
	sdlg_gamepad_mark();
	ImGuiIO &io = ImGui::GetIO();
	const float dead = 8000.0f;   /* the SDL gamepad dead zone, as ImGui's SDL3 backend uses it */
	if (sdl_axis == SDL_GAMEPAD_AXIS_LEFT_TRIGGER || sdl_axis == SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) {
		const float v = value > 0 ? (float)value / 32767.0f : 0.0f;
		io.AddKeyAnalogEvent(sdl_axis == SDL_GAMEPAD_AXIS_LEFT_TRIGGER ? ImGuiKey_GamepadL2 : ImGuiKey_GamepadR2, v > 0.1f, v);
		return;
	}
	ImGuiKey lo, hi;
	switch (sdl_axis) {
		case SDL_GAMEPAD_AXIS_LEFTX: lo = ImGuiKey_GamepadLStickLeft; hi = ImGuiKey_GamepadLStickRight; break;
		case SDL_GAMEPAD_AXIS_LEFTY: lo = ImGuiKey_GamepadLStickUp; hi = ImGuiKey_GamepadLStickDown; break;
		case SDL_GAMEPAD_AXIS_RIGHTX: lo = ImGuiKey_GamepadRStickLeft; hi = ImGuiKey_GamepadRStickRight; break;
		case SDL_GAMEPAD_AXIS_RIGHTY: lo = ImGuiKey_GamepadRStickUp; hi = ImGuiKey_GamepadRStickDown; break;
		default: return;
	}
	io.AddKeyAnalogEvent(lo, value < -dead, value < -dead ? (float)-value / 32768.0f : 0.0f);
	io.AddKeyAnalogEvent(hi, value > dead, value > dead ? (float)value / 32767.0f : 0.0f);
}

/* (U12c) once per frame, after the backend's own frame (ImGui_ImplSDL3_NewFrame clears HasGamepad while its
 * pad list is empty) and before ImGui::NewFrame: a connected pad keeps the flag, so the keys fed above are not
 * wiped and gamepad navigation stays on */
void savedlg_ui_input_lost(void) {
	if (!ImGui::GetCurrentContext()) return;
	ImGui::GetIO().ClearInputKeys();
}

void savedlg_ui_gamepad_frame(int pad_connected) {
	if (!ImGui::GetCurrentContext()) return;
	if (pad_connected) sdlg_gamepad_mark();
}

}   /* extern "C" */
