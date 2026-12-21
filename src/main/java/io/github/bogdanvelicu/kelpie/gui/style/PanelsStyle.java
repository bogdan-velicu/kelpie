package io.github.bogdanvelicu.kelpie.gui.style;

import io.github.bogdanvelicu.kelpie.gui.StyleState;
import io.github.bogdanvelicu.kelpie.gui.Ui;
import io.github.bogdanvelicu.kelpie.gui.Widgets;
import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * The classic look: one floating, draggable panel per {@link Category}. Left-click a module to
 * toggle it, right-click to expand its settings inline, middle-click to bind a key. Drag a title
 * bar to move a panel; right-click it (or click the +/− glyph) to collapse. Long panels scroll.
 * Typing filters every panel (panels without a match hide). Positions, collapsed state, expanded
 * modules and scroll offsets are remembered per panel.
 */
public final class PanelsStyle implements ClickGuiStyle {
    private static final int SEARCH_W = 190;
    private static final int TOP = 28;

    @Override
    public String id() {
        return "panels";
    }

    @Override
    public String displayName() {
        return "Panels";
    }

    @Override
    public String description() {
        return "Floating, draggable panel per category";
    }

    private static int headerH(Theme t) {
        return t.rowHeight + 4;
    }

    /**
     * Default layout. Panels are dealt into the currently shortest column as collapsed headers;
     * then each column's spare height (down to the dock) is shared out in order: a panel opens
     * with as many rows as fit (its {@code maxH}) and stays collapsed if fewer than three would.
     * So the first open never overlaps, at any screen size or GUI scale.
     */
    private void place(Ui ui, StyleState st) {
        Theme t = ui.t;
        int pw = t.panelWidth, gap = 6, hh = headerH(t), rowH = t.rowHeight;
        int cols = Math.max(1, (ui.width() - 12 + gap) / (pw + gap));
        int x0 = (ui.width() - (cols * (pw + gap) - gap)) / 2;
        int limit = ui.height() - DOCK_SPACE - 8;
        List<List<Category>> columns = new ArrayList<>();
        int[] colH = new int[cols];
        for (int i = 0; i < cols; i++) {
            columns.add(new ArrayList<>());
            colH[i] = TOP;
        }
        for (Category cat : Category.values()) {
            int c = 0;
            for (int i = 1; i < cols; i++) {
                if (colH[i] < colH[c]) {
                    c = i;
                }
            }
            columns.get(c).add(cat);
            colH[c] += hh + gap;
        }
        st.panels.clear();
        for (int c = 0; c < cols; c++) {
            int spare = limit - colH[c];
            int y = TOP;
            for (Category cat : columns.get(c)) {
                int content = Widgets.modules(cat, "").size() * rowH;
                StyleState.PanelState p = st.panel(cat.name());
                p.x = x0 + c * (pw + gap);
                p.y = y;
                int give = Math.min(content, spare - 3);
                if (content > 0 && give >= Math.min(content, 3 * rowH)) {
                    p.collapsed = false;
                    p.maxH = give;
                    spare -= give + 3;
                    y += hh + give + 3 + gap;
                } else {
                    p.collapsed = true;
                    p.maxH = 0;
                    y += hh + gap;
                }
            }
        }
        st.placed = true;
        st.values.put("layoutW", String.valueOf(ui.width()));
        st.values.put("layoutH", String.valueOf(ui.height()));
    }

    /** True when the screen got smaller than the one the panels were laid out for (window resize / GUI scale). */
    private static boolean shrunk(Ui ui, StyleState st) {
        try {
            return ui.width() < Integer.parseInt(st.value("layoutW", "0")) * 9 / 10
                    || ui.height() < Integer.parseInt(st.value("layoutH", "0")) * 9 / 10;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    public void render(Ui ui, StyleState st, String query) {
        Theme t = ui.t;
        if (!st.placed || st.panels.size() < Category.values().length || shrunk(ui, st)) {
            place(ui, st);
        }
        // Search + reset, top centre.
        int sh = t.rowHeight + 3;
        int sx = (ui.width() - SEARCH_W) / 2;
        Widgets.textField(ui, ui.host().searchField(), sx, 6, SEARCH_W, sh, "Search modules… (just type)", "search");
        Widgets.button(ui, sx + SEARCH_W + 4, 6, ui.textW("Reset layout") + 10, sh, "Reset layout", "panels:reset", false,
                () -> st.placed = false);

        int pw = t.panelWidth;
        int hh = headerH(t);
        int rowH = t.rowHeight;
        int r = t.panelRadius;
        for (String key : new ArrayList<>(st.panels.keySet())) {
            Category cat;
            try {
                cat = Category.valueOf(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            List<Module> mods = Widgets.modules(cat, query);
            boolean searching = !query.isEmpty();
            if (searching && mods.isEmpty()) {
                continue;
            }
            StyleState.PanelState p = st.panel(key);
            p.x = Math.max(-pw + 30, Math.min(ui.width() - 30, p.x));
            p.y = Math.max(0, Math.min(ui.height() - hh, p.y));
            boolean collapsed = p.collapsed && !searching;
            List<Widgets.Row> rows = Widgets.rows(mods, st, searching);
            int content = 0;
            for (Widgets.Row row : rows) {
                Module m = row.module();
                content += rowH;
                if (st.expanded.contains("m:" + m.getName())) {
                    content += Widgets.settingsHeight(ui, st, m) + 2;
                }
            }
            boolean anyExpanded = mods.stream().anyMatch(m -> st.expanded.contains("m:" + m.getName()));
            int screenMax = Math.max(rowH * 3, ui.height() - DOCK_SPACE - (p.y + hh) - 6);
            // The default layout gives each panel a height budget; expanding settings or searching lifts it.
            int maxBody = p.maxH > 0 && !anyExpanded && !searching ? Math.min(p.maxH, screenMax) : screenMax;
            float open = ui.anim(List.of("panelopen", key), collapsed ? 0f : 1f, t.openSpeed);
            int bodyH = Math.round(Math.min(content, maxBody) * open);
            int h = hh + (bodyH > 0 ? bodyH + 3 : 0);

            ui.surface(p.x, p.y, pw, h, r, ui.col(ThemeColor.BACKGROUND));
            int hc = Widgets.header(ui, p.x, p.y, pw, hh, r, cat.getDisplayName(), bodyH == 0);
            long on = mods.stream().filter(Module::isEnabled).count();
            String glyph = collapsed ? "+" : "−";
            int gx = p.x + pw - t.padding - ui.textW(glyph);
            ui.textV(glyph, gx, p.y, hh, hc);
            String count = on + "/" + mods.size();
            ui.textRight(count, gx - 5, p.y, hh, ColorUtil.fade(hc, 0.7f));
            ui.hit(p.x, p.y, pw, hh, "panel:" + key, (b, mx, my) -> {
                bringToFront(st, key);
                if (b == 1) {
                    p.collapsed = !p.collapsed;
                    return true;
                }
                double dx = mx - p.x, dy = my - p.y;
                ui.host().beginDrag((x, y) -> {
                    p.x = (int) Math.round(x - dx);
                    p.y = (int) Math.round(y - dy);
                });
                return true;
            });
            ui.hit(gx - 3, p.y, ui.textW(glyph) + 6, hh, "panel:" + key + ":collapse", (b, mx, my) -> {
                if (b != 0) {
                    return false;
                }
                p.collapsed = !p.collapsed;
                return true;
            });
            if (bodyH <= 0) {
                continue;
            }
            int by = p.y + hh + 1;
            ui.hit(p.x, by, pw, bodyH + 2, null, (b, mx, my) -> {
                bringToFront(st, key);
                return true; // swallow clicks on gaps
            });
            int off = Widgets.beginScroll(ui, st, "panel:" + key, p.x, by, pw, bodyH);
            int y = by - off;
            for (Widgets.Row row : rows) {
                Module m = row.module();
                String ek = "m:" + m.getName();
                boolean expanded = st.expanded.contains(ek);
                Widgets.moduleRow(ui, m, p.x + 2, y, pw - 4, rowH, query,
                        new Widgets.RowOptions(false, true, expanded, false, false, false).in(row, st),
                        "module:" + m.getName(), (b, mx, my) -> {
                            bringToFront(st, key);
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
                y += rowH;
                if (expanded) {
                    int sh2 = Widgets.settingsHeight(ui, st, m);
                    ui.rect(p.x + 2, y, pw - 4, sh2 + 1, ui.col(ThemeColor.PANEL));
                    ui.rect(p.x + 2, y, 1, sh2 + 1, ui.col(ThemeColor.ACCENT));
                    Widgets.settings(ui, st, m, p.x + 3, y, pw - 5);
                    y += sh2 + 2;
                }
            }
            Widgets.endScroll(ui, st, "panel:" + key, p.x, by, pw, bodyH, content);
        }
    }

    private static void bringToFront(StyleState st, String key) {
        StyleState.PanelState p = st.panels.remove(key);
        if (p != null) {
            st.panels.put(key, p);
        }
    }
}
