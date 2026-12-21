package io.github.bogdanvelicu.kelpie.gui;

import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The ClickGUI's immediate-mode toolkit: a themed drawing layer over {@link HudCanvas} plus the
 * per-frame list of interactive regions ("hits").
 *
 * <p>Styles redraw everything every frame and, while drawing, register a {@link Hit} for each
 * clickable / scrollable thing. Input is dispatched against the hits of the last completed frame,
 * topmost (last registered) first, so what is clicked is always exactly what was drawn. Hits are
 * clipped to the current scissor, so rows scrolled out of a list cannot be clicked.
 *
 * <p>Every colour goes through {@link #a(int)}, which applies the screen's open-fade alpha.
 */
public final class Ui {
    /** Click handler; return {@code true} if the click was consumed. Buttons: 0 left, 1 right, 2 middle. */
    @FunctionalInterface
    public interface Click {
        boolean click(int button, double mx, double my);
    }

    /** Scroll handler; {@code amount} is positive for wheel-up. */
    @FunctionalInterface
    public interface Scroll {
        boolean scroll(double amount);
    }

    /** Receives mouse movement while a drag started by a click is in progress. */
    public interface Drag {
        void drag(double mx, double my);

        default void release() {
        }
    }

    /** One interactive region. {@code tag} is a stable name tests (and debugging) use to find it. */
    public record Hit(int x, int y, int w, int h, int layer, String tag, Click click, Scroll scroll) {
        public boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    final ClickGuiScreen host;
    HudCanvas c;
    public Theme t;
    public double mx, my;
    float dt;
    float alpha = 1f;
    int layer;
    List<Hit> hits = new ArrayList<>();
    private List<int[]> blockers = new ArrayList<>();
    private List<int[]> prevBlockers = new ArrayList<>();
    private final Deque<int[]> clips = new ArrayDeque<>();
    private final Map<Object, Float> anims = new HashMap<>();
    final Map<String, Integer> scrollMax = new HashMap<>();
    String tooltip;

    Ui(ClickGuiScreen host) {
        this.host = host;
    }

    void begin(HudCanvas canvas, Theme theme, double mouseX, double mouseY, float deltaSeconds, float fade) {
        this.c = canvas;
        this.t = theme;
        this.mx = mouseX;
        this.my = mouseY;
        this.dt = deltaSeconds;
        this.alpha = fade;
        this.layer = 0;
        this.hits = new ArrayList<>();
        this.prevBlockers = blockers;
        this.blockers = new ArrayList<>();
        this.clips.clear();
        this.tooltip = null;
    }

    // ── Screen / layout info ──

    public int width() {
        return c.width();
    }

    public int height() {
        return c.height();
    }

    public ClickGuiScreen host() {
        return host;
    }

    public int col(ThemeColor key) {
        return t.color(key);
    }

    /** Applies the open-fade alpha to a colour. */
    public int a(int argb) {
        return alpha >= 1f ? argb : ColorUtil.fade(argb, alpha);
    }

    // ── Layers (overlays such as the theme editor sit on a higher layer) ──

    /** Everything registered afterwards belongs to {@code layer}; lower layers lose hover under its blockers. */
    public void setLayer(int layer) {
        this.layer = layer;
    }

    /** Marks a rectangle as opaque for lower layers (they stop showing hover there next frame). */
    public void blocker(int x, int y, int w, int h) {
        blockers.add(new int[] {x, y, w, h, layer});
    }

    // ── Hit registration ──

    public void hit(int x, int y, int w, int h, String tag, Click click) {
        addHit(x, y, w, h, tag, click, null);
    }

    public void scrollHit(int x, int y, int w, int h, String tag, Scroll scroll) {
        addHit(x, y, w, h, tag, null, scroll);
    }

    private void addHit(int x, int y, int w, int h, String tag, Click click, Scroll scroll) {
        int[] r = clipped(x, y, w, h);
        if (r != null) {
            hits.add(new Hit(r[0], r[1], r[2], r[3], layer, tag, click, scroll));
        }
    }

    private int[] clipped(int x, int y, int w, int h) {
        int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
        int[] clip = clips.peek();
        if (clip != null) {
            x0 = Math.max(x0, clip[0]);
            y0 = Math.max(y0, clip[1]);
            x1 = Math.min(x1, clip[0] + clip[2]);
            y1 = Math.min(y1, clip[1] + clip[3]);
        }
        return x1 > x0 && y1 > y0 ? new int[] {x0, y0, x1 - x0, y1 - y0} : null;
    }

    /** True when the mouse is over the rectangle, inside the current clip and not covered by a higher layer. */
    public boolean hovered(int x, int y, int w, int h) {
        if (mx < x || mx >= x + w || my < y || my >= y + h) {
            return false;
        }
        int[] clip = clips.peek();
        if (clip != null && (mx < clip[0] || mx >= clip[0] + clip[2] || my < clip[1] || my >= clip[1] + clip[3])) {
            return false;
        }
        for (int[] b : prevBlockers) {
            if (b[4] > layer && mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3]) {
                return false;
            }
        }
        return !host.dragActive();
    }

    // ── Clipping ──

    public void pushClip(int x, int y, int w, int h) {
        int[] parent = clips.peek();
        int[] r = {x, y, Math.max(0, w), Math.max(0, h)};
        if (parent != null) {
            int x0 = Math.max(x, parent[0]), y0 = Math.max(y, parent[1]);
            int x1 = Math.min(x + w, parent[0] + parent[2]), y1 = Math.min(y + h, parent[1] + parent[3]);
            r = new int[] {x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0)};
        }
        clips.push(r);
        c.pushClip(r[0], r[1], r[2], r[3]);
    }

    public void popClip() {
        clips.pop();
        c.popClip();
    }

    // ── Animation ──

    /**
     * Moves the value stored under {@code key} towards {@code target} (exponential approach) and
     * returns it. {@code speed} 1 settles in roughly 150 ms; 0 means instant.
     */
    public float anim(Object key, float target, float speed) {
        Float cur = anims.get(key);
        float v;
        if (cur == null || speed <= 0f) {
            v = target;
        } else {
            float k = 1f - (float) Math.exp(-dt * 22f * speed);
            v = cur + (target - cur) * k;
            if (Math.abs(target - v) < 0.002f) {
                v = target;
            }
        }
        anims.put(key, v);
        return v;
    }

    /** Hover progress (0-1) of {@code key} using the theme's hover speed. */
    public float hoverAnim(Object key, boolean hovered) {
        return anim(key, hovered ? 1f : 0f, t.hoverSpeed);
    }

    // ── Primitives ──

    public void rect(int x, int y, int w, int h, int argb) {
        int c2 = a(argb);
        if (ColorUtil.alpha(c2) > 0 && w > 0 && h > 0) {
            c.rect(x, y, w, h, c2);
        }
    }

    public void round(int x, int y, int w, int h, int r, int argb) {
        round(x, y, w, h, r, argb, true, true);
    }

    public void round(int x, int y, int w, int h, int r, int argb, boolean top, boolean bottom) {
        int c2 = a(argb);
        if (ColorUtil.alpha(c2) > 0) {
            c.roundedRect(x, y, w, h, r, c2, top, bottom);
        }
    }

    public void roundOutline(int x, int y, int w, int h, int r, int argb) {
        int c2 = a(argb);
        if (ColorUtil.alpha(c2) > 0) {
            c.roundedOutline(x, y, w, h, r, c2);
        }
    }

    public void gradient(int x, int y, int w, int h, int top, int bottom) {
        c.gradient(x, y, w, h, a(top), a(bottom));
    }

    /** Soft drop shadow (when the theme enables it) under a rounded rectangle. */
    public void shadow(int x, int y, int w, int h, int r) {
        if (!t.shadow) {
            return;
        }
        int sc = col(ThemeColor.SHADOW);
        for (int i = 4; i >= 1; i--) {
            round(x - i + 1, y - i + 3, w + 2 * i - 2, h + 2 * i - 2, r + i, ColorUtil.fade(sc, 0.32f / i));
        }
    }

    /** A themed surface: shadow, rounded fill and (when enabled) outline. */
    public void surface(int x, int y, int w, int h, int r, int fill) {
        shadow(x, y, w, h, r);
        round(x, y, w, h, r, fill);
        if (t.outline) {
            roundOutline(x, y, w, h, r, col(ThemeColor.OUTLINE));
        }
    }

    // ── Text ──

    public float fs() {
        return t.fontScale;
    }

    /** Visual height of one line of text at the theme's font scale. */
    public int textH() {
        return Math.round(8 * t.fontScale);
    }

    public int textW(String s) {
        return (int) Math.ceil(c.textWidth(s) * t.fontScale);
    }

    public void text(String s, int x, int y, int argb) {
        int c2 = a(argb);
        if (ColorUtil.alpha(c2) >= 8) {
            c.scaledText(s, x, y, c2, t.fontScale, t.textShadow);
        }
    }

    /** Text vertically centred in a row of height {@code h}. */
    public void textV(String s, int x, int y, int h, int argb) {
        text(s, x, y + (h - textH() + 1) / 2, argb);
    }

    public void textCentered(String s, int cx, int y, int argb) {
        text(s, cx - textW(s) / 2, y, argb);
    }

    /** Text right-aligned to {@code rightX}, vertically centred in a row of height {@code h}. */
    public void textRight(String s, int rightX, int y, int h, int argb) {
        textV(s, rightX - textW(s), y, h, argb);
    }

    /** Shortens {@code s} with an ellipsis so it fits in {@code maxW}. */
    public String fit(String s, int maxW) {
        if (textW(s) <= maxW) {
            return s;
        }
        String e = "…";
        int end = s.length();
        while (end > 0 && textW(s.substring(0, end) + e) > maxW) {
            end--;
        }
        return end <= 0 ? "" : s.substring(0, end) + e;
    }

    /** Greedy word wrap to {@code maxW}. */
    public List<String> wrap(String s, int maxW) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String trial = line.length() == 0 ? word : line + " " + word;
            if (textW(trial) > maxW && line.length() > 0) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(trial);
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }

    /** Readable text colour (dark or light) on top of {@code fill}. */
    public int onColor(int fill) {
        return ColorUtil.luminance(fill) > 0.6f ? 0xFF111114 : 0xFFFFFFFF;
    }

    /** Queues a tooltip drawn above everything at the mouse (first one wins this frame). */
    public void tooltip(String s) {
        if (tooltip == null && s != null && !s.isBlank()) {
            tooltip = s;
        }
    }
}
