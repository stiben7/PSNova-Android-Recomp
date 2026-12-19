/* stats_overlay.inc -- the on screen stats, part of overlay.cpp. Level 1 is a one line pill: a pace dot, the frame rate,
 * the newest frames as bars, the 1% low, then heat and battery. Level 2 is a card that adds load, memory and renderer
 * numbers. Plain values are white; yellow and red only mark a problem. A value this device does not give has no row.
 * The player picks the place (osd_x, osd_y), the size (osd_size) and the opacity (osd_alpha). */
static const ImU32 ST_LEVEL[3] = {IM_COL32(94, 226, 160, 255), IM_COL32(255, 200, 70, 255), IM_COL32(255, 105, 105, 255)};
static float st_median(const float *ms, int n) {
	static float s[METRICS_GRAPH]; if (n <= 0) return 0;
	std::copy(ms, ms + n, s); std::nth_element(s, s + n / 2, s + n); return s[n / 2];
}
/* a frame against the usual one: on pace, late, very late */
static int st_pace(float ms, float target) { return target <= 0 || ms <= target * 1.15f ? 0 : ms >= target * 2.0f ? 2 : 1; }
static int st_heat(float c) { return c >= 85 ? 2 : c >= 75 ? 1 : 0; }
static int st_load(float pct) { return pct >= 97 ? 2 : pct >= 88 ? 1 : 0; }
static int st_battery(bool *charging) {   /* asked every 5 s: the system call is not free */
	static double at = -1e9; static int pct = -1; static bool chg;
	const double t = ImGui::GetTime();
	if (t - at > 5 || t < at) { at = t; const SDL_PowerState p = SDL_GetPowerInfo(nullptr, &pct); chg = p == SDL_POWERSTATE_CHARGING || p == SDL_POWERSTATE_CHARGED; if (p == SDL_POWERSTATE_NO_BATTERY) pct = -1; }
	*charging = chg; return pct;
}
struct StatsPen {
	ImDrawList *dl; ImFont *font; float fs, al;
	ImU32 fade(ImU32 c) const { const ImU32 a = (c >> IM_COL32_A_SHIFT) & 255; return (c & ~IM_COL32_A_MASK) | ((ImU32)(a * al) << IM_COL32_A_SHIFT); }
	float width(const char *t, float k = 1) const { return font->CalcTextSizeA(fs * k, FLT_MAX, 0, t).x; }
	void text(float x, float y, ImU32 c, const char *t, float k = 1, bool bold = false) const {
		dl->AddText(font, fs * k, ImVec2(x, y), c, t);
		if (bold) dl->AddText(font, fs * k, ImVec2(x + ImMax(0.6f, fs * k * 0.035f), y), c, t);
	}
	void right(float xr, float y, ImU32 c, const char *t, float k = 1) const { text(xr - width(t, k), y, c, t, k); }
	/* dark blue glass with a thin bright rim and a light line along the top */
	void glass(ImVec2 a, ImVec2 b, float r) const {
		const float lw = ImMax(1.0f, fs * 0.06f);
		dl->AddRectFilled(ImVec2(a.x, a.y + fs * 0.12f), ImVec2(b.x, b.y + fs * 0.12f), fade(IM_COL32(0, 0, 0, 60)), r);
		dl->AddRectFilled(a, b, fade(IM_COL32(8, 20, 48, 205)), r);
		dl->AddRect(a, b, fade(IM_COL32(135, 224, 255, 90)), r, lw);
		dl->AddLine(ImVec2(a.x + r, a.y + lw), ImVec2(b.x - r, a.y + lw), fade(IM_COL32(200, 240, 255, 70)), lw);
	}
	void bars(float x, float y, float w, float h, const MetricsSnapshot &m, int n, float target) const {
		if (n > m.nframes) n = m.nframes;
		if (n < 2) return;
		const float step = w / n, gap = step > 3 ? 1.0f : 0.0f;
		for (int i = 0; i < n; i++) {
			const float ms = m.frame_ms[m.nframes - n + i]; const int lv = st_pace(ms, target);
			const float b = h * ImClamp(ms / (target * 2.0f), 0.10f, 1.0f);
			dl->AddRectFilled(ImVec2(x + i * step, y + h - b), ImVec2(x + (i + 1) * step - gap, y + h), lv ? ST_LEVEL[lv] : IM_COL32(135, 224, 255, 215), step > 5 ? 1.0f : 0.0f);
		}
	}
};
static const ImU32 ST_WHITE = IM_COL32(240, 248, 255, 255), ST_SOFT = IM_COL32(205, 222, 242, 255), ST_GREY = IM_COL32(142, 168, 202, 255);
static ImU32 st_colour(int level, ImU32 plain) { return level ? ST_LEVEL[level] : plain; }
/* where a block of this size goes: 0 left or top, 1 middle (sideways only), 2 right or bottom */
static ImVec2 stats_place(float w, float h, float fs) {
	const ImVec2 ds = ImGui::GetIO().DisplaySize; const float m = fs * 0.7f;
	const int px = settings_int("osd_x", 0), py = settings_int("osd_y", 0);
	return ImVec2(px == 1 ? (ds.x - w) * 0.5f : px == 2 ? ds.x - w - m : m, py ? ds.y - h - m : m + g_bar_h * g_bar_vis);
}

static void stats_pill(const StatsPen &p, const MetricsSnapshot &m) {
	const float fs = p.fs, target = st_median(m.frame_ms, m.nframes);
	const int last = m.nframes ? st_pace(m.frame_ms_avg, target) : 0, pace = ImMax(last, m.low1_fps > 0 ? ImMin(1, st_pace(1000.0f / m.low1_fps, target)) : 0);
	char fps[16], low[16], temp[16], bat[16]; std::snprintf(fps, sizeof fps, "%.0f", m.fps);
	const bool hl = m.low1_fps > 0, ht = m.machine && m.soc_temp_c > 0; bool chg = false; const int bl = st_battery(&chg);
	if (hl) std::snprintf(low, sizeof low, "%.0f", m.low1_fps);
	if (ht) std::snprintf(temp, sizeof temp, "%.0f\xc2\xb0", m.soc_temp_c);
	if (bl >= 0) std::snprintf(bat, sizeof bat, "%d%%", bl);
	/* values keep the room of their widest text, so the pill does not twitch as they change */
	const float g = fs * 0.55f, s = fs * 0.28f, dot = fs * 0.24f, nw = p.width("60"), fw = ImMax(nw, p.width(fps)), gw = fs * 3.4f, ic = fs * 0.5f;
	const float lw = hl ? ImMax(nw, p.width(low)) : 0, u1 = p.width("fps", 0.8f), u2 = p.width("1%", 0.8f), tw = ht ? ImMax(p.width("60\xc2\xb0"), p.width(temp)) : 0, bw = bl >= 0 ? p.width(bat) : 0;
	float w = fs * 0.7f * 2 + dot * 2 + s * 1.4f + fw + s + u1 + g + gw;
	if (hl) w += g + u2 + s + lw;
	if (ht || bl >= 0) w += g * 2;
	if (ht) w += ic + s + tw;
	if (bl >= 0) w += (ht ? g : 0) + ic * 1.7f + s + bw;
	const float h = fs * 1.75f; const ImVec2 o = stats_place(w, h, fs);
	p.glass(o, ImVec2(o.x + w, o.y + h), h * 0.5f);
	const float cy = o.y + h * 0.5f, ty = cy - fs * 0.5f, uy = ty + fs * 0.16f; float x = o.x + fs * 0.7f;
	p.dl->AddCircleFilled(ImVec2(x + dot, cy), dot * 1.7f, (ST_LEVEL[pace] & ~IM_COL32_A_MASK) | IM_COL32(0, 0, 0, 55), 20);
	p.dl->AddCircleFilled(ImVec2(x + dot, cy), dot, ST_LEVEL[pace], 20); x += dot * 2 + s * 1.4f;
	p.text(x + fw - p.width(fps), ty, st_colour(last, ST_WHITE), fps, 1, true); x += fw + s;
	p.text(x, uy, ST_GREY, "fps", 0.8f); x += u1 + g;
	p.bars(x, cy - fs * 0.46f, gw, fs * 0.92f, m, 24, target); x += gw;
	if (hl) { x += g; p.text(x, uy, ST_GREY, "1%", 0.8f); x += u2 + s; p.right(x + lw, ty, st_colour(st_pace(1000.0f / m.low1_fps, target), ST_SOFT), low); x += lw; }
	if (ht || bl >= 0) { x += g; p.dl->AddLine(ImVec2(x, cy - fs * 0.42f), ImVec2(x, cy + fs * 0.42f), IM_COL32(135, 224, 255, 85), ImMax(1.0f, fs * 0.06f)); x += g; }
	const float il = ImMax(1.0f, fs * 0.08f);
	if (ht) {   /* a thermometer */
		const ImU32 c = st_colour(st_heat(m.soc_temp_c), ST_SOFT); const float mx = x + ic * 0.5f;
		p.dl->AddLine(ImVec2(mx, cy - fs * 0.36f), ImVec2(mx, cy + fs * 0.2f), c, fs * 0.16f); p.dl->AddCircleFilled(ImVec2(mx, cy - fs * 0.36f), fs * 0.08f, c, 12); p.dl->AddCircleFilled(ImVec2(mx, cy + fs * 0.24f), fs * 0.18f, c, 16);
		x += ic + s; p.right(x + tw, ty, c, temp); x += tw + (bl >= 0 ? g : 0);
	}
	if (bl >= 0) {   /* a battery, filled as far as it is charged */
		const ImU32 c = chg ? ST_LEVEL[0] : st_colour(bl <= 10 ? 2 : bl <= 20 ? 1 : 0, ST_SOFT); const float bwid = ic * 1.45f, bh = fs * 0.46f;
		p.dl->AddRect(ImVec2(x, cy - bh * 0.5f), ImVec2(x + bwid, cy + bh * 0.5f), c, fs * 0.1f, il);
		p.dl->AddRectFilled(ImVec2(x + bwid + il * 0.5f, cy - bh * 0.2f), ImVec2(x + bwid + il * 2, cy + bh * 0.2f), c);
		p.dl->AddRectFilled(ImVec2(x + il * 1.6f, cy - bh * 0.5f + il * 1.6f), ImVec2(x + il * 1.6f + (bwid - il * 3.2f) * ImClamp(bl / 100.0f, 0.06f, 1.0f), cy + bh * 0.5f - il * 1.6f), c);
		x += ic * 1.7f + s; p.text(x, ty, c, bat);
	}
}

static void stats_card(const StatsPen &p, const MetricsSnapshot &m) {
	const float fs = p.fs, pad = fs * 0.85f, lh = fs * 1.5f, W = fs * 17.5f, gh = fs * 2.4f, target = st_median(m.frame_ms, m.nframes);
	struct Row { const char *label; char v[40]; float share; int level; } r[6]; int n = 0;
	auto add = [&](const char *l, float share, int lv) -> char * { r[n].label = l; r[n].share = share; r[n].level = lv; return r[n++].v; };
	if (m.machine) {
		if (m.gpu_pct >= 0) { char *v = add("GPU", m.gpu_pct / 100, 0); if (m.gpu_clock_mhz > 0) std::snprintf(v, 40, "%.0f%%  %.0f MHz", m.gpu_pct, m.gpu_clock_mhz); else std::snprintf(v, 40, "%.0f%%", m.gpu_pct); }
		if (m.cpu_total_pct >= 0) std::snprintf(add("CPU", m.cpu_total_pct / 100, st_load(m.cpu_total_pct)), 40, "%.0f%%", m.cpu_total_pct);
		else if (m.cpu_game_pct >= 0) std::snprintf(add("CPU", m.cpu_game_pct / 100, st_load(m.cpu_game_pct)), 40, "%.0f%%", m.cpu_game_pct);
		if (m.ram_total_mb > 0) std::snprintf(add("RAM", m.ram_used_mb / m.ram_total_mb, m.ram_used_mb / m.ram_total_mb > 0.92f ? 2 : m.ram_used_mb / m.ram_total_mb > 0.85f ? 1 : 0), 40, "%.1f / %.1f GB", m.ram_used_mb / 1024, m.ram_total_mb / 1024);
		if (m.soc_temp_c > 0) std::snprintf(add("Heat", m.soc_temp_c / 100, st_heat(m.soc_temp_c)), 40, "%.0f \xc2\xb0""C", m.soc_temp_c);
	}
	bool chg = false; const int bl = st_battery(&chg);
	if (bl >= 0) std::snprintf(add("Battery", bl / 100.0f, chg ? 0 : bl <= 10 ? 2 : bl <= 20 ? 1 : 0), 40, chg ? "%d%%  charging" : "%d%%", bl);
	char a[64], b[64], c[64]; const int rs = m.render_scale > 0 ? m.render_scale : 1;
	std::snprintf(a, sizeof a, "%d x %d  (x%d)", 960 * rs, 544 * rs, rs);
	if (m.render_ms >= 0) std::snprintf(b, sizeof b, "%u draws, %.1f ms", m.draws, m.render_ms); else std::snprintf(b, sizeof b, "%u draws", m.draws);
	std::snprintf(c, sizeof c, "%.0f%%", m.speed * 100);
	const struct { const char *l, *v; int lv; } f[3] = {{"Picture", a, 0}, {"Renderer", b, 0}, {"Game speed", c, m.speed > 0 && m.speed < 0.9f ? 1 : 0}};
	const float head = fs * 2.3f, H = pad * 2 + head + fs * 0.4f + gh + fs * 0.7f + n * lh + fs * 0.5f + 3 * fs * 1.3f;
	const ImVec2 o = stats_place(W, H, fs); const float xl = o.x + pad, xr = o.x + W - pad; float y = o.y + pad;
	p.glass(o, ImVec2(o.x + W, o.y + H), fs * 0.8f);
	char t[48]; std::snprintf(t, sizeof t, "%.0f", m.fps);
	p.text(xl, y, st_colour(m.nframes ? st_pace(m.frame_ms_avg, target) : 0, ST_WHITE), t, 2.2f, true);
	p.text(xl + p.width(t, 2.2f) + fs * 0.35f, y + fs * 1.1f, ST_GREY, "fps", 0.95f);
	std::snprintf(t, sizeof t, "%.1f ms", m.frame_ms_avg); p.right(xr, y + fs * 0.1f, ST_SOFT, t);
	if (m.low1_fps > 0) { std::snprintf(t, sizeof t, "1%% low  %.0f", m.low1_fps); p.right(xr, y + fs * 1.2f, st_colour(st_pace(1000.0f / m.low1_fps, target), ST_GREY), t, 0.9f); }
	y += head + fs * 0.4f;
	p.dl->AddRectFilled(ImVec2(xl, y), ImVec2(xr, y + gh), IM_COL32(135, 224, 255, 18), fs * 0.25f);
	p.bars(xl, y, xr - xl, gh, m, 90, target);
	{ const float ly = y + gh * 0.5f; p.dl->AddLine(ImVec2(xl, ly), ImVec2(xr, ly), IM_COL32(255, 255, 255, 45), 1.0f); }   /* (the usual frame) */
	y += gh + fs * 0.7f;
	for (int i = 0; i < n; i++, y += lh) {
		const float bh = ImMax(2.0f, fs * 0.16f), by = y + fs * 1.12f;
		p.text(xl, y, ST_GREY, r[i].label, 0.95f); p.right(xr, y, st_colour(r[i].level, ST_WHITE), r[i].v, 0.95f);
		p.dl->AddRectFilled(ImVec2(xl, by), ImVec2(xr, by + bh), IM_COL32(135, 224, 255, 34), bh * 0.5f);
		p.dl->AddRectFilled(ImVec2(xl, by), ImVec2(xl + (xr - xl) * ImClamp(r[i].share, 0.01f, 1.0f), by + bh), r[i].level ? ST_LEVEL[r[i].level] : IM_COL32(135, 224, 255, 220), bh * 0.5f);
	}
	y += fs * 0.5f;
	for (const auto &e : f) { p.text(xl, y, ST_GREY, e.l, 0.85f); p.right(xr, y, st_colour(e.lv, ST_SOFT), e.v, 0.85f); y += fs * 1.3f; }
}
static void build_stats(ImDrawList *dl) {
	const int level = metrics_osd_level();
	if (level <= 0 || g_intro) return;
	const float H = ImGui::GetIO().DisplaySize.y, k = ImClamp((float)settings_float("osd_size", 1.0), 0.5f, 2.0f);
	const StatsPen p = {dl, ImGui::GetFont(), ImMax(8.0f, H / 45.0f * k), ImClamp((float)settings_float("osd_alpha", 0.85), 0.0f, 1.0f)};
	if (level == 1) stats_pill(p, g_snap); else stats_card(p, g_snap);
}
