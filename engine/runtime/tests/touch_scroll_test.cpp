/* touch_scroll_test.cpp: a finger on a scrolling list (ui_theme.h touch_event / touch_scroll). A tap presses the control,
 * an up or down drag scrolls and presses nothing, a sideways drag moves a slider, a flick goes on and a touch stops it.
 * c++ -std=c++17 -I ../ui -I ../core -I ../../third_party/imgui touch_scroll_test.cpp ../ui/ui_text.c ../../third_party/imgui/imgui*.cpp */
#include "imgui.h"
#include "ui_theme.h"
static int bad, clicks; static float slider = 0.5f, scroll, room; static double now = 1;
#define CHECK(c) do { if (!(c)) { printf("FAIL %d: %s\n", __LINE__, #c); bad++; } } while (0)
static void frame(int n = 1) {
	while (n--) {
		ImGuiIO &io = ImGui::GetIO(); io.DisplaySize = ImVec2(800, 600); io.DeltaTime = 1 / 60.0f; now += 1 / 60.0;
		ImGui::NewFrame(); ImGui::SetNextWindowPos(ImVec2(0, 0)); ImGui::SetNextWindowSize(ImVec2(800, 600));
		ImGui::Begin("w", nullptr, ImGuiWindowFlags_NoDecoration | ImGuiWindowFlags_NoMove); ImGui::BeginChild("page");
		for (int i = 0; i < 60; i++) {
			ImGui::PushID(i);
			if (i % 2) { if (ImGui::Button("button", ImVec2(700, 40))) clicks++; }
			else { ImGui::SetNextItemWidth(700); ImGui::SliderFloat("##s", &slider, 0, 1); }
			ImGui::PopID();
		}
		ui::touch_scroll(); scroll = ImGui::GetScrollY(); room = ImGui::GetScrollMaxY();
		ImGui::EndChild(); ImGui::End(); ImGui::Render();
	}
}
static void finger(int kind, float x, float y) {   /* as overlay.cpp: what touch_event leaves is ImGui's */
	if (ui::touch_event(kind, x, y, now)) return;
	ImGuiIO &io = ImGui::GetIO(); io.AddMousePosEvent(x, y); if (kind != 1) io.AddMouseButtonEvent(0, kind == 0);
}
static void drag(float x0, float y0, float x1, float y1, int steps, bool lift = true) {
	finger(0, x0, y0); frame();
	for (int i = 1; i <= steps; i++) { finger(1, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps); frame(); }
	if (lift) finger(2, x1, y1);
	frame();
}
int main(void) {
	ImGui::CreateContext(); ImGuiIO &io = ImGui::GetIO(); io.IniFilename = nullptr; io.BackendFlags |= ImGuiBackendFlags_RendererHasTextures;
	frame(3);
	CHECK(room > 500);
	float by = 0; { ImGui::NewFrame(); ImGui::EndFrame(); } by = 60;   /* (found below: the first button's row) */
	for (float y = 20; y < 120 && !clicks; y += 8) { finger(0, 300, y); frame(); finger(2, 300, y); frame(6); by = y; }
	CHECK(clicks == 1); CHECK(scroll == 0); CHECK(!io.MouseDown[0]);
	slider = 0.5f; clicks = 0;
	drag(300, 400, 300, 200, 20); frame(120);
	CHECK(scroll > 180); CHECK(clicks == 0); CHECK(slider == 0.5f);
	const float at = scroll; drag(300, 100, 300, 300, 20); frame(200); CHECK(scroll < at); CHECK(slider == 0.5f);
	/* a slow drag that stops before the lift does not run on */
	drag(300, 500, 300, 100, 10, false); frame(20); { const float s = scroll; finger(2, 300, 100); frame(30); CHECK(scroll == s); }
	/* a flick runs on; a touch stops it and taps nothing */
	drag(300, 500, 300, 380, 4); { const float s = scroll; frame(5); CHECK(scroll > s + 10); }
	finger(0, 300, 300); frame(2); { const float s = scroll; frame(5); CHECK(scroll == s); finger(2, 300, 300); frame(10); CHECK(scroll == s); CHECK(clicks == 0); }
	/* both ends hold */
	for (int i = 0; i < 12; i++) drag(300, 100, 300, 550, 5);
	frame(200); CHECK(scroll == 0);
	for (int i = 0; i < 40; i++) drag(300, 550, 300, 50, 5);
	frame(200); CHECK(scroll == room);
	for (int i = 0; i < 40; i++) drag(300, 50, 300, 550, 5);
	frame(200);
	/* sideways: the slider */
	slider = 0.5f; for (float y = 10; y < by + 60 && slider == 0.5f; y += 8) drag(200, y, 600, y + 4, 12);
	CHECK(slider > 0.75f); CHECK(scroll == 0);
	puts(bad ? "FAILED" : "touch_scroll_test: ok"); ImGui::DestroyContext(); return bad != 0;
}
