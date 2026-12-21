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
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A compact, keyboard-friendly "command palette": a big search box, a row of category chips and a
 * single list of modules underneath. Left-click toggles, right-click expands settings inline,
 * middle-click binds. Keyboard: Up/Down move the highlight, Enter toggles it, Right/Left expand or
 * collapse its settings, Esc clears the search.
 */
public final class SpotlightStyle implements ClickGuiStyle {

    @Override
    public String id() {
        return "spotlight";
    }

    @Override
    public String displayName() {
        return "Spotlight";
    }

    @Override
    public String description() {
        return "Search-first palette with category chips";
    }

    private static List<Module> results(StyleState st, String query) {
        String chip = st.value("chip", "ALL");
        List<Module> out = new ArrayList<>();
        for (Module m : ModuleManager.getModules()) {
            if ((chip.equals("ALL") || m.getCategory().name().equals(chip)) && Widgets.matches(m, query)) {
                out.add(m);
            }
        }
        if (!query.isEmpty()) {
            out.sort(Comparator.comparingInt((Module m) -> Widgets.relevance(m, query)).thenComparing(Module::getName));
        } else {
            out.sort(Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER));
        }
        return out;
    }

    private static int cursor(StyleState st) {
        try {
            return Integer.parseInt(st.value("cursor", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public void render(Ui ui, StyleState st, String query) {
        Theme t = ui.t;
        int pad = t.padding;
        int rowH = t.rowHeight + 3;
        int W = Math.min(ui.width() - 20, 320);
        int x = (ui.width() - W) / 2;
        int y = Math.max(8, ui.height() / 10);
        int bottom = ui.height() - DOCK_SPACE - 6;
        if (!query.equals(st.value("lastQuery", ""))) {
            st.values.put("lastQuery", query);
            st.values.put("cursor", "0");
            st.scroll.put("results", 0f);
        }

        // Search box: a large field with its own surface.
        int fh = Math.max(20, rowH + 5);
        ui.shadow(x, y, W, fh, t.panelRadius);
        Widgets.textField(ui, ui.host().searchField(), x, y, W, fh, "Search " + ModuleManager.getModules().size()
                + " modules…", "search");
        y += fh + 6;

        // Category chips (wrapping).
        String chip = st.value("chip", "ALL");
        int cx = x;
        int chipH = ui.textH() + 6;
        List<String[]> chips = new ArrayList<>();
        chips.add(new String[] {"ALL", "All"});
        for (Category c : Category.values()) {
            chips.add(new String[] {c.name(), c.getDisplayName()});
        }
        for (String[] c : chips) {
            int cw = ui.textW(c[1]) + 10;
            if (cx + cw > x + W) {
                cx = x;
                y += chipH + 3;
            }
            boolean active = chip.equals(c[0]);
            boolean hover = ui.hovered(cx, y, cw, chipH);
            float hp = ui.hoverAnim(List.of("chip", c[0]), hover);
            float ap = ui.anim(List.of("chipon", c[0]), active ? 1f : 0f, t.hoverSpeed);
            int r = Math.min(chipH / 2, t.cornerRadius + 3);
            int fill = ColorUtil.lerp(ui.col(ThemeColor.BACKGROUND), ui.col(ThemeColor.ACCENT), ap);
            ui.round(cx, y, cw, chipH, r, fill);
            if (ap < 0.99f) {
                ui.roundOutline(cx, y, cw, chipH, r, ColorUtil.lerp(ui.col(ThemeColor.OUTLINE), ui.col(ThemeColor.ACCENT), hp));
            }
            int tc = ColorUtil.lerp(ColorUtil.lerp(ui.col(ThemeColor.MUTED_TEXT), ui.col(ThemeColor.TEXT), hp),
                    ui.onColor(ui.col(ThemeColor.ACCENT)), ap);
            ui.textV(c[1], cx + 5, y, chipH, tc);
            ui.hit(cx, y, cw, chipH, "chip:" + c[0], (b, mx, my) -> {
                st.values.put("chip", c[0]);
                st.values.put("cursor", "0");
                st.scroll.put("results", 0f);
                return true;
            });
            cx += cw + 3;
        }
        y += chipH + 6;

        // Results card: families folded under their parent row (flat while searching).
        List<Module> mods = results(st, query);
        List<Widgets.Row> rows = Widgets.rows(mods, st, !query.isEmpty());
        int cur = Math.max(0, Math.min(rows.size() - 1, cursor(st)));
        int content = 0;
        for (Widgets.Row row : rows) {
            Module m = row.module();
            content += rowH;
            if (st.expanded.contains("m:" + m.getName())) {
                content += Widgets.settingsHeight(ui, st, m) + 4;
            }
        }
        int footer = ui.textH() + 6;
        int listH = Math.max(rowH * 3, Math.min(content + 4, bottom - y - footer));
        int cardH = listH + footer;
        ui.surface(x, y, W, cardH, t.panelRadius, ui.col(ThemeColor.BACKGROUND));
        ui.hit(x, y, W, cardH, null, (b, mx, my) -> true);
        int off = Widgets.beginScroll(ui, st, "results", x, y + 2, W, listH - 2);
        int ry = y + 2 - off;
        int rowsTop = y + 2;
        for (int i = 0; i < rows.size(); i++) {
            Widgets.Row row = rows.get(i);
            Module m = row.module();
            final int index = i;
            String ek = "m:" + m.getName();
            boolean expanded = st.expanded.contains(ek);
            if (i == cur && ui.host().searchField().text().length() + rows.size() > 0) {
                ui.round(x + 3, ry + 1, 2, rowH - 2, 1, ColorUtil.fade(ui.col(ThemeColor.ACCENT), 0.9f));
            }
            Widgets.moduleRow(ui, m, x + 6, ry, W - 12, rowH, query,
                    new Widgets.RowOptions(false, true, expanded, true, true, true).in(row, st),
                    "module:" + m.getName(), (b, mx, my) -> {
                        st.values.put("cursor", String.valueOf(index));
                        switch (b) {
                            case 0 -> m.toggle();
                            case 1 -> st.toggleExpanded(ek);
                            case 2 -> ui.host().startBinding(m);
                            default -> {
                                return false;
                            }
                        }
                        return true;
                    });
            ry += rowH;
            if (expanded) {
                int sh = Widgets.settingsHeight(ui, st, m);
                ui.round(x + 10, ry, W - 20, sh + 2, t.cornerRadius, ui.col(ThemeColor.PANEL));
                Widgets.settings(ui, st, m, x + 12, ry + 1, W - 24);
                ry += sh + 4;
            }
        }
        if (mods.isEmpty()) {
            ui.textCentered("Nothing matches \"" + ui.fit(query, 120) + "\"", x + W / 2, rowsTop + 12, ui.col(ThemeColor.MUTED_TEXT));
        }
        Widgets.endScroll(ui, st, "results", x, y + 2, W, listH - 2, content);
        // Footer: counts + key hints.
        int fy = y + listH;
        ui.rect(x + pad, fy, W - 2 * pad, 1, ui.col(ThemeColor.OUTLINE));
        long on = mods.stream().filter(Module::isEnabled).count();
        ui.textV(mods.size() + " shown · " + on + " on", x + pad + 2, fy, footer, ui.col(ThemeColor.MUTED_TEXT));
        String keys = "↑↓ move · Enter toggle · → settings";
        if (ui.textW(keys) < W / 2 + 40) {
            ui.textRight(keys, x + W - pad - 2, fy, footer, ui.col(ThemeColor.MUTED_TEXT));
        }
        // keep the highlighted row visible when moved with the keyboard
        if (st.values.containsKey("ensureVisible")) {
            st.values.remove("ensureVisible");
            int rowTop = 0;
            for (int i = 0; i < cur && i < rows.size(); i++) {
                rowTop += rowH;
                Module m = rows.get(i).module();
                if (st.expanded.contains("m:" + m.getName())) {
                    rowTop += Widgets.settingsHeight(ui, st, m) + 4;
                }
            }
            float s = st.scroll("results");
            if (rowTop < s) {
                st.scroll.put("results", (float) rowTop);
            } else if (rowTop + rowH > s + listH - 2) {
                st.scroll.put("results", (float) (rowTop + rowH - (listH - 2)));
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event, StyleState st, String query) {
        List<Widgets.Row> rows = Widgets.rows(results(st, query), st, !query.isEmpty());
        if (rows.isEmpty()) {
            return false;
        }
        int cur = Math.max(0, Math.min(rows.size() - 1, cursor(st)));
        if (event.isDown() || event.isUp()) {
            cur = Math.floorMod(cur + (event.isDown() ? 1 : -1), rows.size());
            st.values.put("cursor", String.valueOf(cur));
            st.values.put("ensureVisible", "1");
            return true;
        }
        Module m = rows.get(cur).module();
        if (event.isConfirmation()) {
            m.toggle();
            return true;
        }
        if (event.isRight()) {
            st.expanded.add("m:" + m.getName());
            return true;
        }
        if (event.isLeft()) {
            st.expanded.remove("m:" + m.getName());
            return true;
        }
        return false;
    }
}
