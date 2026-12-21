package io.github.bogdanvelicu.kelpie.gui.style;

import io.github.bogdanvelicu.kelpie.gui.StyleState;
import io.github.bogdanvelicu.kelpie.gui.Ui;
import io.github.bogdanvelicu.kelpie.gui.Widgets;
import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A single centred window in three columns: categories (with the search box) on the left, the
 * module list in the middle, the selected module's settings on the right. Click a module to open
 * its settings; click its switch (or right-click the row) to toggle it; middle-click to bind.
 * While searching, the middle column lists matches from every category.
 */
public final class SidebarStyle implements ClickGuiStyle {
    private static final int SIDEBAR_W = 104;

    @Override
    public String id() {
        return "sidebar";
    }

    @Override
    public String displayName() {
        return "Sidebar";
    }

    @Override
    public String description() {
        return "One window: categories, modules, settings";
    }

    @Override
    public void render(Ui ui, StyleState st, String query) {
        Theme t = ui.t;
        int pad = t.padding;
        int rowH = t.rowHeight;
        int W = Math.min(ui.width() - 16, 560);
        int H = Math.min(ui.height() - 16 - DOCK_SPACE, 320);
        int x = (ui.width() - W) / 2;
        int y = 8 + (ui.height() - 16 - DOCK_SPACE - H) / 2;
        int r = t.panelRadius;
        ui.surface(x, y, W, H, r, ui.col(ThemeColor.BACKGROUND));
        ui.hit(x, y, W, H, null, (b, mx, my) -> true);

        // Title bar
        int hh = rowH + 6;
        int hc = Widgets.header(ui, x, y, W, hh, r, "Kelpie", false);
        long enabled = ModuleManager.getModules().stream().filter(Module::isEnabled).count();
        ui.textRight(enabled + " enabled", x + W - pad - 2, y, hh, ColorUtil.fade(hc, 0.75f));

        int top = y + hh + 1;
        int bodyH = H - hh - 1;

        // ── Left: search + categories ──
        int lx = x, lw = SIDEBAR_W;
        ui.rect(lx + lw, top + pad, 1, bodyH - 2 * pad, ui.col(ThemeColor.OUTLINE));
        int fh = rowH + 3;
        Widgets.textField(ui, ui.host().searchField(), lx + pad, top + pad, lw - 2 * pad, fh, "Search…", "search");
        Category selected = category(st);
        int listTop = top + pad + fh + 4;
        int listH = y + H - listTop - pad;
        int off = Widgets.beginScroll(ui, st, "categories", lx, listTop, lw, listH);
        int cy = listTop - off;
        boolean searching = !query.isEmpty();
        for (Category cat : Category.values()) {
            List<Module> mods = Widgets.modules(cat, "");
            long on = mods.stream().filter(Module::isEnabled).count();
            boolean sel = cat == selected && !searching;
            int rx = lx + pad - 2, rw = lw - 2 * pad + 4;
            boolean hover = ui.hovered(rx, cy, rw, rowH);
            float hp = ui.hoverAnim(List.of("cat", cat), hover);
            float sp = ui.anim(List.of("catsel", cat), sel ? 1f : 0f, t.hoverSpeed);
            if (sp > 0.01f) {
                ui.round(rx, cy, rw, rowH, t.cornerRadius, ColorUtil.fade(ui.col(ThemeColor.PANEL), sp));
                ui.round(rx, cy + 3, 2, rowH - 6, 1, ColorUtil.fade(ui.col(ThemeColor.ACCENT), sp));
            }
            if (hp > 0.01f) {
                ui.round(rx, cy, rw, rowH, t.cornerRadius, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            int tc = sel ? ui.col(ThemeColor.TEXT) : ColorUtil.lerp(ui.col(ThemeColor.MUTED_TEXT), ui.col(ThemeColor.TEXT), hp);
            ui.textV(cat.getDisplayName(), rx + 6, cy, rowH, tc);
            String count = on > 0 ? on + "/" + mods.size() : String.valueOf(mods.size());
            ui.textRight(count, rx + rw - 4, cy, rowH, on > 0 ? ui.col(ThemeColor.ACCENT) : ui.col(ThemeColor.MUTED_TEXT));
            ui.hit(rx, cy, rw, rowH, "category:" + cat.name(), (b, mx, my) -> {
                st.values.put("category", cat.name());
                st.scroll.put("modules", 0f);
                ui.host().searchField().set("");
                return true;
            });
            cy += rowH;
        }
        Widgets.endScroll(ui, st, "categories", lx, listTop, lw, listH, Category.values().length * rowH);

        // ── Middle: modules ──
        int mx0 = lx + lw + 1;
        int mw = (W - lw) * 9 / 20;
        ui.rect(mx0 + mw, top + pad, 1, bodyH - 2 * pad, ui.col(ThemeColor.OUTLINE));
        List<Module> mods;
        String title;
        if (searching) {
            mods = new ArrayList<>();
            for (Module m : ModuleManager.getModules()) {
                if (Widgets.matches(m, query)) {
                    mods.add(m);
                }
            }
            mods.sort(Comparator.comparingInt((Module m) -> Widgets.relevance(m, query)).thenComparing(Module::getName));
            title = mods.size() + " result" + (mods.size() == 1 ? "" : "s");
        } else {
            mods = Widgets.modules(selected, "");
            title = selected.getDisplayName();
        }
        ui.textV(title, mx0 + pad + 2, top + pad, fh, ui.col(ThemeColor.TEXT));
        ui.textRight(searching ? "\"" + ui.fit(query, 60) + "\"" : mods.size() + " modules", mx0 + mw - pad, top + pad, fh,
                ui.col(ThemeColor.MUTED_TEXT));
        Module sel = selectedModule(st);
        int mTop = top + pad + fh + 4;
        int mH = y + H - mTop - pad;
        int moff = Widgets.beginScroll(ui, st, "modules", mx0, mTop, mw, mH);
        int my = mTop - moff;
        List<Widgets.Row> rows = Widgets.rows(mods, st, searching);
        for (Widgets.Row row : rows) {
            Module m = row.module();
            Widgets.moduleRow(ui, m, mx0 + pad - 2, my, mw - 2 * pad + 4, rowH + 2, query,
                    new Widgets.RowOptions(m == sel, false, false, true, searching, true).in(row, st),
                    "module:" + m.getName(), (b, cx, cy2) -> {
                        int toggleX = mx0 + mw - pad - Widgets.toggleWidth(ui.t) - 6;
                        if (b == 1 || (b == 0 && cx >= toggleX)) {
                            m.toggle();
                        } else if (b == 2) {
                            ui.host().startBinding(m);
                        } else {
                            st.values.put("module", m.getName());
                            st.scroll.put("settings", 0f);
                        }
                        return true;
                    });
            my += rowH + 2;
        }
        if (mods.isEmpty()) {
            ui.textCentered("No modules match", mx0 + mw / 2, mTop + 10, ui.col(ThemeColor.MUTED_TEXT));
        }
        Widgets.endScroll(ui, st, "modules", mx0, mTop, mw, mH, rows.size() * (rowH + 2));

        // ── Right: settings of the selected module ──
        int sx = mx0 + mw + 1;
        int sw = x + W - sx;
        if (sel == null) {
            String[] hints = {"Click a module: settings", "Switch / right-click: toggle", "Middle-click: bind a key",
                    "Type anywhere to search"};
            int lh = ui.textH() + 4;
            int cyy = top + (bodyH - (hints.length + 1) * lh) / 2;
            ui.textCentered("Select a module", sx + sw / 2, cyy, ui.col(ThemeColor.TEXT));
            for (int i = 0; i < hints.length; i++) {
                ui.textCentered(ui.fit(hints[i], sw - 8), sx + sw / 2, cyy + (i + 1) * lh + 3, ui.col(ThemeColor.MUTED_TEXT));
            }
        } else {
            int sTop = top + pad;
            int sH = y + H - sTop - pad;
            int soff = Widgets.beginScroll(ui, st, "settings", sx, sTop, sw, sH);
            int yy = sTop - soff;
            // Module header: name + enable toggle
            int tw = Widgets.toggleWidth(t);
            ui.textV(ui.fit(sel.getName(), sw - 3 * pad - tw - 4), sx + pad, yy, fh,
                    sel.isEnabled() ? ui.col(ThemeColor.MODULE_ENABLED) : ui.col(ThemeColor.TEXT));
            Widgets.toggle(ui, sx + sw - pad - tw - 4, yy, fh, sel.isEnabled(), "selected-enabled");
            ui.hit(sx + sw - pad - tw - 8, yy, tw + 8, fh, "selected:toggle", (b, a1, a2) -> {
                sel.toggle();
                return true;
            });
            yy += fh;
            ui.textV(sel.getCategory().getDisplayName(), sx + pad, yy, ui.textH() + 2, ui.col(ThemeColor.ACCENT));
            yy += ui.textH() + 4;
            if (sel.getDescription() != null && !sel.getDescription().isBlank()) {
                for (String line : ui.wrap(sel.getDescription(), sw - 2 * pad - 4)) {
                    ui.text(line, sx + pad, yy, ui.col(ThemeColor.MUTED_TEXT));
                    yy += ui.textH() + 2;
                }
            }
            yy += 3;
            ui.rect(sx + pad, yy, sw - 2 * pad - 4, 1, ui.col(ThemeColor.OUTLINE));
            yy += 3;
            if (sel.getSettings().isEmpty()) {
                ui.textV("No settings", sx + pad, yy, rowH, ui.col(ThemeColor.MUTED_TEXT));
                yy += rowH;
            }
            yy += Widgets.settings(ui, st, sel, sx, yy, sw - 4);
            Widgets.endScroll(ui, st, "settings", sx, sTop, sw, sH, yy + soff - sTop);
        }
    }

    private static Category category(StyleState st) {
        try {
            return Category.valueOf(st.value("category", Category.values()[0].name()));
        } catch (IllegalArgumentException e) {
            return Category.values()[0];
        }
    }

    private static Module selectedModule(StyleState st) {
        String name = st.value("module", null);
        if (name == null) {
            return null;
        }
        for (Module m : ModuleManager.getModules()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        return null;
    }
}
