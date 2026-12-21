package io.github.bogdanvelicu.kelpie.modules.hud;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;

/**
 * The state of the walk in progress as text on screen: its goal, the path's length, nodes searched and timings. {@link PathExecutor#debugSnapshot()} is
 * updated every tick while a walk searches or moves and is {@code null} once the last walk ends.
 */
public class PathfinderDebugHud extends Module {
    /** Panel background (semi-transparent black), matching the other debug overlays. */
    private static final int PANEL_BG = 0x90000000;
    private static final int TITLE_COLOR = 0xFF55FFFF;
    private static final int ROW_COLOR = 0xFFFFFFFF;

    public PathfinderDebugHud() {
        super("Pathfinder Debug HUD", Category.MISC,
                "Shows goal, path length and search times during a walk. For finding walking bugs.");
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public boolean visible() {
                return PathExecutor.debugSnapshot() != null; // only while a path is being walked
            }

            @Override
            public void render(HudCanvas c) {
                PathExecutor.DebugSnapshot snap = PathExecutor.debugSnapshot();
                if (snap == null) {
                    return;
                }
                String state = "State: " + snap.state();
                String goal = "Goal: (" + snap.goalX() + ", " + snap.goalY() + ", " + snap.goalZ() + ")";
                String pathLen = "Path Length: " + snap.pathLength();
                String nodes = "Nodes: " + snap.nodes();
                String timings = "Executor: " + snap.timings();

                int pad = 3;
                int line = c.lineHeight() + 1;
                int x = 4;
                int y = 20; // below the vanilla hotbar/effects area, like the other debug HUDs

                int widest = max(c.textWidth("Pathfinder Debug"),
                        c.textWidth(state), c.textWidth(goal), c.textWidth(pathLen),
                        c.textWidth(nodes), c.textWidth(timings));
                int rows = 6;
                c.rect(x - pad, y - pad, widest + pad * 2, line * rows + pad * 2 - 1, PANEL_BG);

                int ty = y;
                c.text("§lPathfinder Debug", x, ty, TITLE_COLOR);
                ty += line;
                c.text(state, x, ty, ROW_COLOR);
                ty += line;
                c.text(goal, x, ty, ROW_COLOR);
                ty += line;
                c.text(pathLen, x, ty, ROW_COLOR);
                ty += line;
                c.text(nodes, x, ty, ROW_COLOR);
                ty += line;
                c.text(timings, x, ty, ROW_COLOR);
            }
        };
    }

    private static int max(int first, int... rest) {
        int m = first;
        for (int v : rest) {
            if (v > m) {
                m = v;
            }
        }
        return m;
    }
}
