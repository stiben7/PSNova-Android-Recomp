/* psnova_pages.inc - this app's own menu pages (included by overlay.cpp): Graphics, Game, Interface. Every row here changes
 * something this game really draws or does; a setting the game can't use has no row. */
static bool pn_choice(const char *key, int def, const char *const *names, int n) {   /* a setting that is an index */
	int v = settings_int(key, def); v = v < 0 ? 0 : v >= n ? n - 1 : v;
	if (!ui::segmented(names, n, &v)) return false;
	settings_set_int(key, v); save_settings(); return true;
}
static bool pn_toggle(const char *key, int def) {
	bool on = settings_int(key, def) != 0;
	if (!ui::toggle(key, &on)) return false;
	settings_set_int(key, on ? 1 : 0); save_settings(); return true;
}
static bool pn_percent(const char *key, double def, float lo, float hi) {   /* a share, shown in percent */
	float v = (float)settings_float(key, def) * 100.0f; char id[40]; std::snprintf(id, sizeof id, "##%s", key);
	ImGui::SetNextItemWidth(-FLT_MIN);
	if (!ui::slider_float(id, &v, lo, hi, "%.0f%%")) return false;
	settings_set_float(key, v / 100.0f); save_settings(); return true;
}

static void page_graphics(void) {
	section_label("Resolution");
	if (ui::rows_begin("g_res")) {
		ui::row("Internal resolution", "Draws the game at 2 or more times the Vita's 960 x 544. Sharper, but harder on the GPU.", ui_tr("mark.next_scene"));
		{	int rs = gfx_gpu_render_scale_wanted(), mx = gfx_gpu_render_scale_max(), v = rs - 1;
			static char names[8][16]; const char *labels[8]; if (mx > 8) mx = 8;
			for (int n = 1; n <= mx; n++) { std::snprintf(names[n - 1], sizeof names[0], "x%d##rs", n); labels[n - 1] = names[n - 1]; }
			if (ui::segmented(labels, mx, &v)) gfx_gpu_render_scale_request(v + 1);
			ImGui::TextDisabled("%d x %d", 960 * rs, 544 * rs); }
		ui::row("Picture fit", "How the game's picture fills the screen.", note_s("aspect"));
		{	int am = window_get_aspect(); const char *names[3] = {"Fit##pf", "Stretch##pf", "Fill##pf"};
			if (ui::segmented(names, 3, &am)) window_set_aspect(am); }
		ui::row("Screen shape", "Auto matches your screen. A narrower shape like 4:3 trims the sides of the picture and moves the HUD in, so nothing is stretched.", note_s("screen_shape"));
		{	static const char *const ids[5] = {"auto", "16:9", "16:10", "3:2", "4:3"};
			char cur[16]; settings_str("screen_shape", "auto", cur, sizeof cur);
			int v = 0; for (int i = 0; i < 5; i++) if (!std::strcmp(cur, ids[i])) v = i;
			const char *names[5] = {"Auto##ss", "16:9##ss", "16:10##ss", "3:2##ss", "4:3##ss"};
			if (ui::segmented(names, 5, &v)) { settings_set_str("screen_shape", ids[v]); save_settings(); }
			uint32_t pw = 0, ph = 0; window_pixel_size(&pw, &ph);
			if (pw && ph) ImGui::TextDisabled("Your screen: %u x %u, %.2f : 1", pw, ph, (double)pw / ph); }
		ui::row("Sharpening", "Sharpens the finished picture. It helps most at x1 and x2.", note_flt("sharpen", settings_float("sharpen", 0.35)));
		pn_percent("sharpen", 0.35, 0, 100);
		ui::rows_end();
	}
	section_label("Light and shadow");
	if (ui::rows_begin("g_light")) {
		ui::row("Shadow edges", "Original keeps the Vita's hard edges.", note_int("shadow_filter", settings_int("shadow_filter", 1)));
		{	const char *names[3] = {"Original##sh", "Soft##sh", "Softer##sh"}; pn_choice("shadow_filter", 1, names, 3); }
		if (gfx_gpu_ssao_supported()) {
			ui::row("Ambient occlusion", "Adds soft shade in corners and under objects. The Vita game does not have this.", note_int("ssao", settings_int("ssao", 0)));
			pn_toggle("ssao", 0);
			ui::row("Ambient occlusion strength", nullptr, note_flt("ssao_strength", settings_float("ssao_strength", 1.0)));
			ImGui::BeginDisabled(settings_int("ssao", 0) == 0); pn_percent("ssao_strength", 1.0, 0, 200); ImGui::EndDisabled();
		}
		ui::row("Bloom", "The glow around bright things. 100% is the original look.", note_flt("bloom", settings_float("bloom", 1.0)));
		pn_percent("bloom", 1.0, 0, 100);
		ui::rows_end();
	}
	section_label("Image quality");
	if (ui::rows_begin("g_img")) {
		ui::row("Anti aliasing", "FXAA smooths jagged edges.", note_int("post_aa", settings_int("post_aa", 1)));
		{	const char *names[2] = {"Off##aa", "FXAA##aa"}; pn_choice("post_aa", 1, names, 2); }
		ui::row("Anisotropic filtering", "Keeps ground and wall textures clear at a distance.", note_int("anisotropy", settings_int("anisotropy", DEFAULT_ANISOTROPY)));
		{	static const int an[5] = {1, 2, 4, 8, 16}; const char *names[5] = {"Off##af", "x2##af", "x4##af", "x8##af", "x16##af"};
			const int cur = settings_int("anisotropy", DEFAULT_ANISOTROPY); int v = 0; for (int i = 0; i < 5; i++) if (an[i] == cur) v = i;
			if (ui::segmented(names, 5, &v)) { settings_set_int("anisotropy", an[v]); save_settings(); } }
		ui::rows_end();
	}
	section_label("Screen");
	if (ui::rows_begin("g_scr")) {
		ui::row("Screen sync", "Mailbox has the lowest delay without tearing. V-Sync waits longer for the screen.", ui_tr("mark.after_restart"));
		{	static const char *const ids[3] = {"vsync", "mailbox", "immediate"}; char cur[16]; settings_str("present_mode", "", cur, sizeof cur);
			int v = !strcmp(cur, "mailbox") ? 1 : !strcmp(cur, "immediate") ? 2 : cur[0] ? 0 : DEFAULT_VULKAN_MAILBOX;
			const char *names[3] = {"V-Sync##pm", "Mailbox##pm", "Off##pm"};
			if (ui::segmented(names, 3, &v)) { settings_set_str("present_mode", ids[v]); save_settings(); } }
		ui::rows_end();
	}
}

/* the first rows of the Controls page */
static void psnova_menu_buttons(void) {
	section_label("Menus");
	if (ui::rows_begin("c_menu")) {
		ui::row("Swap A and B in menus", "Only for these settings, the save list and the app's own screens. The game's buttons stay the same.", note_int("menu_swap_ab", settings_int("menu_swap_ab", 0)));
		pn_toggle("menu_swap_ab", 0);
		ui::rows_end();
	}
}

static void page_psnova(void) {
	prefs_load();
	if (!ui::rows_begin("pn_game")) return;
	ui::row("Frame rate", "30 is the original. 60 runs at the right speed.", note_int("frame_rate", P.fr));
	{	static const char *const all[3] = {"30##fr", "60##fr", "120##fr"};
		int l[3], n = fr_list(display_frame_rates_allowed(), l), cur = fr_effective(P.fr, display_frame_rates_allowed()), v = 0;
		const char *names[3]; for (int i = 0; i < n; i++) { names[i] = all[l[i] >= 120 ? 2 : l[i] >= 60 ? 1 : 0]; if (l[i] == cur) v = i; }
		if (ui::segmented(names, n, &v)) set_frame_rate(l[v]);
		if (cur >= 120) { ImGui::PushTextWrapPos(0.0f); ImGui::TextColored(ui::warn, "120 is experimental. It needs a 120 Hz screen and a fast device. The speed stays right when the frame rate drops."); ImGui::PopTextWrapPos(); } }
	ui::row("Camera speed", "How fast the right stick turns the camera.", note_flt("camera_speed", settings_float("camera_speed", 1.0)));
	pn_percent("camera_speed", 1.0, 25, 150);
	ui::row(ui_tr("game.volume"), nullptr, note_flt("volume", P.vol));
	{ float pct = P.vol * 100.0f; ImGui::SetNextItemWidth(-FLT_MIN); if (ui::slider_float("##vol", &pct, 0.0f, 100.0f, "%.0f%%")) set_volume(pct / 100.0f); }
#ifdef __ANDROID__
	ui::row("Saves", "Load a backup, or import a save from Vita Native or Vita3K. The game closes first.");
	if (ImGui::Button("Load or import##saves", ImVec2(-FLT_MIN, 0))) SDL_SendAndroidMessage(0x8001, 0);   // (NativActivity.onUnhandledMessage)
#endif
	if (cheats_count() > 0) {
		ui::row(ui_tr("game.cheats"), ui_tr("game.cheats_help"));
		for (int i = 0, n = cheats_count(); i < n; i++) {
			char name[80], note[160], id[24]; int is_on = 0; cheats_get(i, name, sizeof name, note, sizeof note, &is_on);
			ui::row(name, note[0] ? note : nullptr); snprintf(id, sizeof id, "cheat%d", i);
			bool b = is_on != 0; if (ui::toggle(id, &b)) { cheats_set(i, b ? 1 : 0); save_settings(); }
		}
	}
	ui::rows_end();
}

static void draw_cog(ImDrawList *dl, const CogPrefs &p, ImVec2 c, float r, int pressed);   /* (below) */
extern "C" int window_cog_state(CogPrefs *p);
extern "C" void window_cog_reload(void);
static void page_interface(void) {
	bool ch = false;
	CogPrefs cp; window_cog_state(&cp);
	section_label("Settings button");
	if (ui::rows_begin("i_cog")) {
		ui::row("Show the button", "Start + Select always opens these settings, also when the button is off.", note_int("cog", cp.on));
		ch |= pn_toggle("cog", 1);
		ImGui::BeginDisabled(!cp.on);
		ui::row("Style", "Drag the button in the game to move it.", note_int("cog_style", cp.style));
		{	const char *names[3] = {"Gear##cs", "Photon##cs", "Dots##cs"}; ch |= pn_choice("cog_style", 0, names, 3);
			CogPrefs q = cp; q.alpha = cog_clamp(cp.alpha, 0.15f, 1); const ImVec2 ds = ImGui::GetIO().DisplaySize;
			const float r = ImMin(cog_radius(ds.x, ds.y, cp.size), ImGui::GetFontSize() * 3.0f);
			const ImVec2 at = ImGui::GetCursorScreenPos(); ImGui::Dummy(ImVec2(r * 2.4f, r * 2.4f));
			draw_cog(ImGui::GetWindowDrawList(), q, ImVec2(at.x + r * 1.2f, at.y + r * 1.2f), r, 0); }
		ui::row("Size", nullptr, note_flt("cog_size", settings_float("cog_size", 1.0)));
		ch |= pn_percent("cog_size", 1.0, 60, 200);
		ui::row("Opacity", nullptr, note_flt("cog_alpha", settings_float("cog_alpha", 0.7)));
		ch |= pn_percent("cog_alpha", 0.7, 15, 100);
		ui::row("Lock the position", "A locked button can not be moved by accident.", note_int("cog_lock", cp.lock));
		ch |= pn_toggle("cog_lock", 0);
		if (ImGui::Button("Reset position")) { settings_set_float("cog_x", COG_X_DEFAULT); settings_set_float("cog_y", COG_Y_DEFAULT); save_settings(); ch = true; }
		ImGui::EndDisabled();
		ui::rows_end();
	}
	if (ch) window_cog_reload();
	section_label("On screen stats");
	if (ui::rows_begin("i_osd")) {
		ui::row("Show", "Pill is one small line. Full adds load, memory and renderer details.", note_int("osd", metrics_osd_level()));
		{	const char *names[3] = {"Off##osd", "Pill##osd", "Full##osd"}; int l = metrics_osd_level(); if (ui::segmented(names, 3, &l)) set_osd(l); }
		ImGui::BeginDisabled(metrics_osd_level() == 0);
		ui::row("Side", nullptr, note_int("osd_x", settings_int("osd_x", 0)));
		{	const char *names[3] = {"Left##ox", "Middle##ox", "Right##ox"}; pn_choice("osd_x", 0, names, 3); }
		ui::row("Edge", nullptr, note_int("osd_y", settings_int("osd_y", 0)));
		{	const char *names[2] = {"Top##oy", "Bottom##oy"}; pn_choice("osd_y", 0, names, 2); }
		ui::row("Stats size", nullptr, note_flt("osd_size", settings_float("osd_size", 1.0)));
		pn_percent("osd_size", 1.0, 60, 180);
		ui::row("Background opacity", nullptr, note_flt("osd_alpha", settings_float("osd_alpha", 0.85)));
		pn_percent("osd_alpha", 0.85, 0, 100);
		ImGui::EndDisabled();
		ui::rows_end();
	}
	section_label("Settings window");
	if (ui::rows_begin("i_menu")) {
		ui::row("Pause the game while open", "Off keeps the game running behind the settings.", note_int("menu_pause", settings_int("menu_pause", 0)));
		if (pn_toggle("menu_pause", 0)) { g_menu_pause = settings_int("menu_pause", 0) != 0; apply_pause(); }
		ui::rows_end();
	}
	section_label("Touch controls");
	if (ui::rows_begin("i_osb")) {
		ui::row("On screen buttons", SDL_HasGamepad() ? "Automatic hides them now, because this device has a controller." : "Automatic shows them when no controller is found.", note_s("osb"));
		{	static const char *const ids[3] = {"auto", "on", "off"}; const char *names[3] = {"Automatic##osb", "Always##osb", "Off##osb"};
			char cur[8]; settings_str("osb", "auto", cur, sizeof cur); int v = !strcmp(cur, "on") ? 1 : !strcmp(cur, "off") ? 2 : 0;
			if (ui::segmented(names, 3, &v)) { settings_set_str("osb", ids[v]); save_settings(); } }
		ui::row("Button size", nullptr, note_flt("osb_size", settings_float("osb_size", 1.0)));
		pn_percent("osb_size", 1.0, 75, 150);
		ui::row("Button opacity", nullptr, note_flt("osb_alpha", settings_float("osb_alpha", 1.0)));
		pn_percent("osb_alpha", 1.0, 20, 100);
		ui::rows_end();
	}
	ImGui::PushTextWrapPos(0.0f); ImGui::TextDisabled("%s", "Touch anywhere else on the picture to use the Vita's own touch screen."); ImGui::PopTextWrapPos();
}
