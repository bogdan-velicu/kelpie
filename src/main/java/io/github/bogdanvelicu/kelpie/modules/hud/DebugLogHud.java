package io.github.bogdanvelicu.kelpie.modules.hud;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;

import java.util.List;

/**
 * The latest lines of the {@link DebugLog} (macro decisions, module toggles, errors) in a corner of the screen, so that
 * they need not go to chat. Every line is also saved to {@code .minecraft/Kelpie/logs/debug-<date>.log}. Drawn at a fixed
 * top-left anchor.
 */
public class DebugLogHud extends Module {
    private static final int PLATE_COLOR = 0x90000000;
    private static final int LINE_COLOR = 0xFFDDDDDD;

    private final NumberSetting maxLines = number("Max Lines", "How many lines to keep on screen.",
            10, 1, 50, 1);

    private final NumberSetting textSize = number("Text Size", "How big the lines are drawn.",
            1.0, 0.5, 3.0, 0.1);

    private final BooleanSetting background = bool("Background", "Darken the area behind the lines.", true);

    public DebugLogHud() {
        super("Debug Log HUD", Category.MISC,
                "Shows the latest lines of Kelpie's own log on screen: what macros decide, and errors.");
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public boolean visible() {
                return !DebugLog.isEmpty();
            }

            @Override
            public void render(HudCanvas c) {
                List<String> lines = DebugLog.recent(maxLines.getInt());
                if (lines.isEmpty()) {
                    return;
                }
                float s = (float) textSize.getDouble();
                int x = 4;
                int y = 4;
                int lh = Math.round(c.lineHeight() * s) + 1;

                if (background.isEnabled()) {
                    int w = 8;
                    for (String line : lines) {
                        w = Math.max(w, Math.round(c.textWidth(line) * s) + 8);
                    }
                    c.rect(x, y, w, lh * lines.size() + 4, PLATE_COLOR);
                }

                int ty = y + 3;
                for (String line : lines) {
                    c.scaledText(line, x + 4, ty, LINE_COLOR, s);
                    ty += lh;
                }
            }
        };
    }
}
