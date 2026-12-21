package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;

import java.util.List;
import java.util.function.Supplier;

/** A titled stats box with "Label: value" rows and the run time, shared by the macros. */
public final class MacroHud {
    private MacroHud() {
    }

    /** A row: label and value. */
    public record Row(String label, String value) {
    }

    public static HudComponent of(BooleanSetting show, String title, Supplier<List<Row>> rows) {
        return new HudComponent() {
            @Override
            public boolean visible() {
                return show == null || show.isEnabled();
            }

            @Override
            public void render(HudCanvas c) {
                List<Row> r = rows.get();
                int line = c.lineHeight() + 2;
                int w = c.textWidth(title) + 8;
                for (Row row : r) {
                    w = Math.max(w, c.textWidth(row.label + ": " + row.value) + 8);
                }
                int x = 4;
                int y = 4;
                c.rect(x - 2, y - 2, w, line * (r.size() + 1) + 2, 0x90000000);
                c.text("§d§l" + title, x, y, 0xFFFFFFFF);
                for (Row row : r) {
                    y += line;
                    c.text("§7" + row.label + ": §f" + row.value, x, y, 0xFFFFFFFF);
                }
            }
        };
    }

    public static String time(long startMs) {
        long s = Math.max(0, (Clock.now() - startMs) / 1000);
        return String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    public static String perHour(double amount, long startMs) {
        double h = Math.max(1e-6, (Clock.now() - startMs) / 3_600_000.0);
        return String.format("%,.0f", amount / h);
    }
}
