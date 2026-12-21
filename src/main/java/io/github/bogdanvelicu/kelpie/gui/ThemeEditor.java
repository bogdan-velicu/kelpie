package io.github.bogdanvelicu.kelpie.gui;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.gui.style.ClickGuiStyle;
import io.github.bogdanvelicu.kelpie.gui.style.StyleRegistry;
import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeManager;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemePresets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The "Customize" overlay: pick a style and a theme, edit every colour live with an HSV picker
 * (saturation/value square, hue bar, alpha bar) or a hex field, tune layout / effect / animation
 * values, then save, save as a copy, reload the theme folder from disk or reset a preset.
 * All edits apply to the live theme immediately; unsaved edits are written when the editor or the
 * GUI closes.
 */
final class ThemeEditor {
    private enum Tab { THEMES, COLOURS, LAYOUT }

    /** One editable colour: a {@link ThemeColor} or the backdrop colour. */
    private record Slot(String key, String label, String hint, boolean alpha,
                        Function<Theme, Integer> get, BiConsumer<Theme, Integer> set) {
    }

    private static final List<Slot> SLOTS = new ArrayList<>();

    static {
        for (ThemeColor c : ThemeColor.values()) {
            SLOTS.add(new Slot(c.key, c.label, c.hint, true, t -> t.color(c), (t, v) -> t.setColor(c, v)));
        }
        SLOTS.add(new Slot("backdrop", "Backdrop", "Colour behind the GUI (strength: Layout → Backdrop dim)", false,
                t -> t.backdropColor, (t, v) -> t.backdropColor = v | 0xFF000000));
    }

    private static Tab tab = Tab.THEMES;
    private static int slotIndex = 4; // accent

    private float hue, sat, val;
    private int alpha = 255;
    private Integer synced; // colour value the HSV fields currently represent
    private final TextField hex = new TextField(9).filter(cp -> cp == '#' || Character.digit(cp, 16) >= 0);
    private String status;
    private long statusAt;

    ThemeEditor() {
        hex.onChange(s -> {
            Integer v = ColorUtil.parseHex(s);
            if (v != null) {
                Slot slot = SLOTS.get(slotIndex);
                apply(slot, slot.alpha() ? v : v | 0xFF000000, true);
            }
        });
    }

    private void flash(String msg) {
        status = msg;
        statusAt = Clock.now();
    }

    void render(Ui ui, ClickGuiScreen host) {
        Theme t = ui.t;
        int pad = t.padding;
        int W = Math.min(ui.width() - 20, 400);
        int H = Math.min(ui.height() - ClickGuiStyle.DOCK_SPACE - 14, 262);
        int x = (ui.width() - W) / 2;
        int y = Math.max(6, (ui.height() - ClickGuiStyle.DOCK_SPACE - H) / 2);
        int r = t.panelRadius;
        ui.blocker(x, y, W, H);
        int bg = ui.col(ThemeColor.BACKGROUND);
        ui.surface(x, y, W, H, r, ColorUtil.withAlpha(bg, Math.max(ColorUtil.alpha(bg), 0xF6)));
        if (!t.outline) {
            ui.roundOutline(x, y, W, H, r, ui.col(ThemeColor.OUTLINE));
        }
        ui.hit(x, y, W, H, "editor", (b, mx, my) -> true);

        int hh = t.rowHeight + 6;
        int hc = Widgets.header(ui, x, y, W, hh, r, "Customize · " + t.name + (ThemeManager.isDirty() ? " •" : ""), false);
        String close = "×";
        int cw = ui.textW(close) + 8;
        ui.textV(close, x + W - pad - cw + 4, y, hh, hc);
        ui.hit(x + W - pad - cw, y, cw, hh, "editor:close", (b, mx, my) -> {
            host.setEditorOpen(false);
            return true;
        });

        // Tabs
        int ty = y + hh + pad;
        int th = t.rowHeight + 2;
        int tx = x + pad;
        for (Tab tb : Tab.values()) {
            String label = switch (tb) {
                case THEMES -> "Themes & Style";
                case COLOURS -> "Colours";
                case LAYOUT -> "Layout & Effects";
            };
            int tw = ui.textW(label) + 14;
            Widgets.button(ui, tx, ty, tw, th, label, "editor:tab:" + tb.name().toLowerCase(Locale.ROOT), tab == tb, () -> tab = tb);
            tx += tw + 3;
        }

        int cy = ty + th + pad;
        int footerH = t.rowHeight + 2 + pad;
        int ch = y + H - cy - footerH - pad;
        switch (tab) {
            case THEMES -> themesTab(ui, host, x + pad, cy, W - 2 * pad, ch);
            case COLOURS -> coloursTab(ui, host, x + pad, cy, W - 2 * pad, ch);
            case LAYOUT -> layoutTab(ui, host, x + pad, cy, W - 2 * pad, ch);
        }

        // Footer
        int fy = y + H - footerH;
        ui.rect(x + pad, fy - 2, W - 2 * pad, 1, ui.col(ThemeColor.OUTLINE));
        int bx = x + pad;
        int bh = t.rowHeight + 1;
        int by = fy + (footerH - bh) / 2 - 1;
        bx += footerButton(ui, bx, by, bh, "Save", "editor:save", true, () -> flash(ThemeManager.save(ThemeManager.current())
                ? "Saved " + ThemeManager.current().id + ".json" : "Save failed (see log)"));
        bx += footerButton(ui, bx, by, bh, "Save as copy", "editor:copy", false, () -> {
            Theme copy = ThemeManager.duplicateCurrent();
            flash("Created " + copy.id + ".json");
        });
        bx += footerButton(ui, bx, by, bh, "Reload folder", "editor:reload", false, () -> {
            ThemeManager.reload();
            synced = null;
            int n = ThemeManager.themes().size();
            int p = ThemeManager.problems().size();
            flash("Reloaded " + n + " themes" + (p > 0 ? ", " + p + " problem(s)" : ""));
        });
        if (ThemePresets.isPreset(t.id)) {
            bx += footerButton(ui, bx, by, bh, "Reset preset", "editor:reset", false, () -> {
                ThemeManager.resetCurrentToPreset();
                synced = null;
                flash("Restored " + ThemeManager.current().name);
            });
        }
        String msg;
        if (status != null && Clock.now() - statusAt < 4000) {
            msg = status;
        } else {
            msg = "Kelpie/themes/" + t.id + ".json";
        }
        ui.textRight(ui.fit(msg, x + W - pad - bx - 4), x + W - pad, by, bh, ui.col(ThemeColor.MUTED_TEXT));
    }

    private static int footerButton(Ui ui, int x, int y, int h, String label, String tag, boolean primary, Runnable r) {
        int w = ui.textW(label) + 12;
        Widgets.button(ui, x, y, w, h, label, tag, primary, r);
        return w + 3;
    }

    // ── Themes & style ──

    private void themesTab(Ui ui, ClickGuiScreen host, int x, int y, int w, int h) {
        Theme t = ui.t;
        int lw = Math.max(120, w * 2 / 5);
        ui.text("Style", x, y, ui.col(ThemeColor.MUTED_TEXT));
        int cy = y + ui.textH() + 4;
        ClickGuiStyle current = StyleRegistry.current();
        int cardH = ui.textH() * 2 + 9;
        for (ClickGuiStyle s : StyleRegistry.all()) {
            boolean active = s == current;
            boolean hover = ui.hovered(x, cy, lw, cardH);
            float hp = ui.hoverAnim(List.of("stylecard", s.id()), hover);
            ui.round(x, cy, lw, cardH, t.cornerRadius + 1, ui.col(ThemeColor.PANEL));
            if (hp > 0.01f) {
                ui.round(x, cy, lw, cardH, t.cornerRadius + 1, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            ui.roundOutline(x, cy, lw, cardH, t.cornerRadius + 1, active ? ui.col(ThemeColor.ACCENT) : ui.col(ThemeColor.OUTLINE));
            ui.text(s.displayName(), x + 6, cy + 3, active ? ui.col(ThemeColor.ACCENT) : ui.col(ThemeColor.TEXT));
            ui.text(ui.fit(s.description(), lw - 12), x + 6, cy + 5 + ui.textH(), ui.col(ThemeColor.MUTED_TEXT));
            ui.hit(x, cy, lw, cardH, "editor:style:" + s.id(), (b, mx, my) -> {
                StyleRegistry.select(s.id());
                return true;
            });
            cy += cardH + 4;
        }
        List<String> problems = ThemeManager.problems();
        if (!problems.isEmpty()) {
            cy += 2;
            ui.text("Theme file problems:", x, cy, 0xFFF87171);
            cy += ui.textH() + 3;
            for (String p : problems) {
                for (String line : ui.wrap(p, lw)) {
                    if (cy + ui.textH() > y + h) {
                        break;
                    }
                    ui.text(line, x, cy, ui.col(ThemeColor.MUTED_TEXT));
                    cy += ui.textH() + 2;
                }
            }
        } else if (cy + ui.textH() * 3 < y + h) {
            cy += 2;
            for (String line : ui.wrap("Themes are JSON files in Kelpie/themes. Copy one, edit it, then press Reload folder.", lw)) {
                ui.text(line, x, cy, ui.col(ThemeColor.MUTED_TEXT));
                cy += ui.textH() + 2;
            }
        }

        // Theme list
        int rx = x + lw + 8, rw = w - lw - 8;
        List<Theme> themes = ThemeManager.themes();
        ui.text("Themes (" + themes.size() + ")", rx, y, ui.col(ThemeColor.MUTED_TEXT));
        int ly = y + ui.textH() + 4;
        int lh = y + h - ly;
        StyleState st = StyleState.of("editor");
        int off = Widgets.beginScroll(ui, st, "themes", rx, ly, rw, lh);
        int ry = ly - off;
        int rowH = ui.textH() * 2 + 8;
        for (Theme th : themes) {
            boolean active = th == ThemeManager.current();
            boolean hover = ui.hovered(rx, ry, rw - 4, rowH);
            float hp = ui.hoverAnim(List.of("themerow", th.id), hover);
            ui.round(rx, ry, rw - 4, rowH - 2, t.cornerRadius + 1, ui.col(ThemeColor.PANEL));
            if (hp > 0.01f) {
                ui.round(rx, ry, rw - 4, rowH - 2, t.cornerRadius + 1, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            if (active) {
                ui.roundOutline(rx, ry, rw - 4, rowH - 2, t.cornerRadius + 1, ui.col(ThemeColor.ACCENT));
            }
            // Mini preview of the theme's own palette.
            int px = rx + 5, py = ry + 4, sw = 26, sh = rowH - 10;
            ui.round(px, py, sw, sh, Math.min(th.panelRadius, 3), th.color(ThemeColor.BACKGROUND) | 0xFF000000);
            ui.rect(px, py, sw, 4, th.color(ThemeColor.HEADER));
            ui.rect(px + 3, py + 6, 14, 2, th.color(ThemeColor.MODULE_ENABLED));
            ui.rect(px + 3, py + 10, 10, 2, th.color(ThemeColor.MODULE_DISABLED));
            ui.rect(px + sw - 7, py + 6, 4, sh - 8, th.color(ThemeColor.ACCENT));
            int nx = px + sw + 6;
            ui.text(ui.fit(th.name, rw - (nx - rx) - 10), nx, ry + 3, active ? ui.col(ThemeColor.ACCENT) : ui.col(ThemeColor.TEXT));
            String sub = (ThemePresets.isPreset(th.id) ? "built-in" : "custom") + (th.author.isEmpty() ? "" : " · " + th.author);
            ui.text(ui.fit(sub, rw - (nx - rx) - 10), nx, ry + 5 + ui.textH(), ui.col(ThemeColor.MUTED_TEXT));
            ui.hit(rx, ry, rw - 4, rowH - 2, "editor:theme:" + th.id, (b, mx, my) -> {
                ThemeManager.select(th.id);
                synced = null;
                return true;
            });
            ry += rowH;
        }
        Widgets.endScroll(ui, st, "themes", rx, ly, rw, lh, themes.size() * rowH);
    }

    // ── Colours ──

    private void apply(Slot slot, int argb, boolean fromHex) {
        Theme t = ThemeManager.current();
        slot.set().accept(t, argb);
        ThemeManager.markDirty();
        synced = slot.get().apply(t);
        if (!fromHex) {
            hex.setSilently(ColorUtil.toHex(synced));
        } else {
            float[] hsv = ColorUtil.toHsv(synced);
            hue = hsv[0];
            sat = hsv[1];
            val = hsv[2];
            alpha = ColorUtil.alpha(synced);
        }
    }

    private void applyHsv(Slot slot) {
        apply(slot, ColorUtil.withAlpha(ColorUtil.fromHsv(hue, sat, val), slot.alpha() ? alpha : 255), false);
    }

    private void sync(Ui ui, Slot slot) {
        int v = slot.get().apply(ui.t);
        if (synced == null || synced != v) {
            float[] hsv = ColorUtil.toHsv(v);
            if (hsv[1] > 0.001f && hsv[2] > 0.001f) {
                hue = hsv[0];
            }
            sat = hsv[1];
            val = hsv[2];
            alpha = ColorUtil.alpha(v);
            synced = v;
            if (!ui.host.isFocused(hex)) {
                hex.setSilently(ColorUtil.toHex(v));
            }
        }
    }

    private void coloursTab(Ui ui, ClickGuiScreen host, int x, int y, int w, int h) {
        Theme t = ui.t;
        int lw = Math.max(110, w * 2 / 5);
        StyleState st = StyleState.of("editor");
        int rowH = ui.textH() + 6;
        int off = Widgets.beginScroll(ui, st, "colours", x, y, lw, h);
        int ry = y - off;
        for (int i = 0; i < SLOTS.size(); i++) {
            Slot s = SLOTS.get(i);
            final int idx = i;
            boolean sel = i == slotIndex;
            boolean hover = ui.hovered(x, ry, lw - 4, rowH);
            float hp = ui.hoverAnim(List.of("slot", s.key()), hover);
            if (sel) {
                ui.round(x, ry, lw - 4, rowH, t.cornerRadius, ui.col(ThemeColor.PANEL));
                ui.round(x, ry + 2, 2, rowH - 4, 1, ui.col(ThemeColor.ACCENT));
            }
            if (hp > 0.01f) {
                ui.round(x, ry, lw - 4, rowH, t.cornerRadius, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            int v = s.get().apply(t);
            checker(ui, x + 5, ry + 2, 14, rowH - 4);
            ui.rect(x + 5, ry + 2, 14, rowH - 4, v);
            ui.roundOutline(x + 4, ry + 1, 16, rowH - 2, 1, ui.col(ThemeColor.OUTLINE));
            ui.textV(ui.fit(s.label(), lw - 32), x + 25, ry, rowH, sel ? ui.col(ThemeColor.TEXT) : ui.col(ThemeColor.MUTED_TEXT));
            ui.hit(x, ry, lw - 4, rowH, "editor:color:" + s.key(), (b, mx, my) -> {
                slotIndex = idx;
                synced = null;
                return true;
            });
            ry += rowH;
        }
        Widgets.endScroll(ui, st, "colours", x, y, lw, h, SLOTS.size() * rowH);

        // Picker
        Slot slot = SLOTS.get(slotIndex);
        sync(ui, slot);
        int px = x + lw + 10;
        int pw = x + w - px;
        ui.text(slot.label(), px, y, ui.col(ThemeColor.TEXT));
        ui.text(ui.fit(slot.hint(), pw), px, y + ui.textH() + 3, ui.col(ThemeColor.MUTED_TEXT));
        int top = y + 2 * ui.textH() + 9;
        int fieldH = t.rowHeight + 2;
        int S = Math.max(40, Math.min(96, Math.min(h - (top - y) - fieldH - 8, pw - 50)));
        // Saturation / value square: one vertical gradient per column.
        for (int i = 0; i < S; i++) {
            int topCol = ColorUtil.fromHsv(hue, i / (float) (S - 1), 1f);
            ui.gradient(px + i, top, 1, S, topCol, 0xFF000000);
        }
        ui.roundOutline(px - 1, top - 1, S + 2, S + 2, 0, ui.col(ThemeColor.OUTLINE));
        int kx = px + Math.round(sat * (S - 1)), ky = top + Math.round((1f - val) * (S - 1));
        ui.roundOutline(kx - 2, ky - 2, 5, 5, 0, val > 0.5f ? 0xFF000000 : 0xFFFFFFFF);
        final int sqX = px, sqY = top, sqS = S;
        ui.hit(px, top, S, S, "editor:sv", (b, mx, my) -> {
            Ui.Drag d = (ax, ay) -> {
                sat = (float) Math.max(0, Math.min(1, (ax - sqX) / (sqS - 1)));
                val = (float) Math.max(0, Math.min(1, 1 - (ay - sqY) / (sqS - 1)));
                applyHsv(slot);
            };
            d.drag(mx, my);
            host.beginDrag(d);
            return true;
        });
        // Hue bar
        int hx = px + S + 6;
        for (int i = 0; i < 6; i++) {
            int y0 = top + S * i / 6, y1 = top + S * (i + 1) / 6;
            ui.gradient(hx, y0, 8, y1 - y0, ColorUtil.fromHsv(i / 6f, 1, 1), ColorUtil.fromHsv((i + 1) / 6f, 1, 1));
        }
        ui.roundOutline(hx - 1, top - 1, 10, S + 2, 0, ui.col(ThemeColor.OUTLINE));
        int hy = top + Math.round(hue * (S - 1));
        ui.rect(hx - 2, hy - 1, 12, 3, 0xFFFFFFFF);
        ui.rect(hx - 1, hy, 10, 1, 0xFF000000);
        ui.hit(hx - 2, top, 12, S, "editor:hue", (b, mx, my) -> {
            Ui.Drag d = (ax, ay) -> {
                hue = (float) Math.max(0, Math.min(0.999, (ay - sqY) / (sqS - 1)));
                applyHsv(slot);
            };
            d.drag(mx, my);
            host.beginDrag(d);
            return true;
        });
        // Alpha bar
        int ax0 = hx + 14;
        if (slot.alpha()) {
            checker(ui, ax0, top, 8, S);
            int opaque = ColorUtil.withAlpha(ColorUtil.fromHsv(hue, sat, val), 255);
            ui.gradient(ax0, top, 8, S, opaque, ColorUtil.withAlpha(opaque, 0));
            ui.roundOutline(ax0 - 1, top - 1, 10, S + 2, 0, ui.col(ThemeColor.OUTLINE));
            int ay = top + Math.round((1f - alpha / 255f) * (S - 1));
            ui.rect(ax0 - 2, ay - 1, 12, 3, 0xFFFFFFFF);
            ui.rect(ax0 - 1, ay, 10, 1, 0xFF000000);
            ui.hit(ax0 - 2, top, 12, S, "editor:alpha", (b, mx, my) -> {
                Ui.Drag d = (ax, ay2) -> {
                    alpha = (int) Math.round(255 * Math.max(0, Math.min(1, 1 - (ay2 - sqY) / (sqS - 1))));
                    applyHsv(slot);
                };
                d.drag(mx, my);
                host.beginDrag(d);
                return true;
            });
        }
        // Preview + values, right of the bars
        int vx = ax0 + (slot.alpha() ? 16 : 0);
        int vw = x + w - vx;
        int cur = slot.get().apply(ui.t);
        if (vw > 30) {
            checker(ui, vx, top, Math.min(vw, 46), 22);
            ui.rect(vx, top, Math.min(vw, 46), 22, cur);
            ui.roundOutline(vx - 1, top - 1, Math.min(vw, 46) + 2, 24, 0, ui.col(ThemeColor.OUTLINE));
            int ly = top + 27;
            String[] lines = {
                    "R " + ColorUtil.red(cur) + "  G " + ColorUtil.green(cur),
                    "B " + ColorUtil.blue(cur) + "  A " + ColorUtil.alpha(cur),
                    String.format(Locale.ROOT, "H %d° S %d%%", Math.round(hue * 360), Math.round(sat * 100)),
                    String.format(Locale.ROOT, "V %d%%", Math.round(val * 100))};
            for (String l : lines) {
                ui.text(ui.fit(l, vw), vx, ly, ui.col(ThemeColor.MUTED_TEXT));
                ly += ui.textH() + 2;
            }
        }
        // Hex input
        int fy = top + S + 6;
        ui.textV("Hex", px, fy, fieldH, ui.col(ThemeColor.MUTED_TEXT));
        int hxw = Math.min(90, pw - ui.textW("Hex") - 6);
        Widgets.textField(ui, hex, px + ui.textW("Hex") + 6, fy, hxw, fieldH, "#AARRGGBB", "editor:hex");
    }

    private static void checker(Ui ui, int x, int y, int w, int h) {
        ui.pushClip(x, y, w, h);
        for (int yy = 0; yy < h; yy += 4) {
            for (int xx = 0; xx < w; xx += 4) {
                ui.rect(x + xx, y + yy, 4, 4, ((xx + yy) / 4) % 2 == 0 ? 0xFFBDBDBD : 0xFF7A7A7A);
            }
        }
        ui.popClip();
    }

    // ── Layout & effects ──

    private void layoutTab(Ui ui, ClickGuiScreen host, int x, int y, int w, int h) {
        Theme t = ui.t;
        StyleState st = StyleState.of("editor");
        List<Theme.Property> props = new ArrayList<>();
        for (Theme.Property p : Theme.PROPERTIES) {
            if (!(p instanceof Theme.ColorProperty)) {
                props.add(p);
            }
        }
        int colW = (w - 10) / 2;
        int rowH = t.rowHeight;
        int half = (props.size() + 1) / 2;
        int off = Widgets.beginScroll(ui, st, "layout", x, y, w, h);
        int maxY = 0;
        for (int col = 0; col < 2; col++) {
            int cx = x + col * (colW + 8);
            int cy = y - off;
            for (int i = col * half; i < Math.min(props.size(), (col + 1) * half); i++) {
                cy += propRow(ui, host, props.get(i), cx, cy, colW);
            }
            maxY = Math.max(maxY, cy + off - y);
        }
        Widgets.endScroll(ui, st, "layout", x, y, w, h, maxY);
    }

    private int propRow(Ui ui, ClickGuiScreen host, Theme.Property p, int x, int y, int w) {
        Theme t = ui.t;
        int rowH = t.rowHeight;
        int pad = 4;
        String tag = "editor:prop:" + p.key();
        int label = ui.col(ThemeColor.TEXT);
        int accent = ui.col(ThemeColor.ACCENT);
        int h = p instanceof Theme.NumberProperty ? rowH + 6 : rowH + 1;
        boolean hover = ui.hovered(x, y, w, h);
        float hp = ui.hoverAnim(List.of("prop", p.key()), hover);
        if (hp > 0.01f) {
            ui.round(x, y, w, h, t.cornerRadius, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
        }
        switch (p) {
            case Theme.NumberProperty n -> {
                String v = n.integral() ? Long.toString(Math.round(n.get(t))) : Widgets.format(n.get(t), n.step());
                ui.textV(ui.fit(n.label(), w - ui.textW(v) - 2 * pad - 4), x + pad, y, rowH, label);
                ui.textRight(v, x + w - pad, y, rowH, accent);
                int sx = x + pad, sw = w - 2 * pad;
                float frac = (float) ((n.get(t) - n.min()) / (n.max() - n.min()));
                Widgets.slider(ui, sx, y + rowH, sw, frac, hover, tag);
                ui.hit(x, y, w, h, tag, (b, mx, my) -> {
                    Ui.Drag d = (ax, ay) -> {
                        double f = Math.max(0, Math.min(1, (ax - sx) / Math.max(1, sw)));
                        n.set(ThemeManager.current(), n.min() + f * (n.max() - n.min()));
                        ThemeManager.markDirty();
                    };
                    d.drag(mx, my);
                    host.beginDrag(d);
                    return true;
                });
            }
            case Theme.BoolProperty bp -> {
                int tw = Widgets.toggleWidth(t);
                ui.textV(ui.fit(bp.label(), w - tw - 2 * pad - 4), x + pad, y, rowH, label);
                Widgets.toggle(ui, x + w - pad - tw, y, rowH, bp.get(t), tag);
                ui.hit(x, y, w, h, tag, (b, mx, my) -> {
                    bp.set(ThemeManager.current(), !bp.get(ThemeManager.current()));
                    ThemeManager.markDirty();
                    return true;
                });
            }
            case Theme.ChoiceProperty cp -> {
                String v = "‹ " + cp.options().get(cp.get(t)) + " ›";
                ui.textV(ui.fit(cp.label(), w - ui.textW(v) - 2 * pad - 4), x + pad, y, rowH, label);
                ui.textRight(v, x + w - pad, y, rowH, accent);
                ui.hit(x, y, w, h, tag, (b, mx, my) -> {
                    cp.set(ThemeManager.current(), cp.get(ThemeManager.current()) + (b == 1 ? -1 : 1));
                    ThemeManager.markDirty();
                    return true;
                });
            }
            case Theme.ColorProperty ignored -> {
            }
        }
        return h + 1;
    }
}
