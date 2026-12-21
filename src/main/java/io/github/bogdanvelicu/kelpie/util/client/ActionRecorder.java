package io.github.bogdanvelicu.kelpie.util.client;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Flight recorder for bug reports. Keeps, in memory only, the last {@link #FRAMES} ticks of what the client did
 * (position, camera, held keys and who holds them, which request steers the camera, hotbar slot, open screen) and
 * the last {@link #EVENTS} decisions ({@link DebugLog} lines, chat, module switches). {@code /bug [what went wrong]}
 * (or {@code /kelpie bug}) writes it all, with the enabled modules and their settings, to
 * {@code .minecraft/Kelpie/bugs/bug-<time>.txt}. Nothing leaves the computer.
 */
public final class ActionRecorder {
    /** One minute of ticks. */
    static final int FRAMES = 1200;
    static final int EVENTS = 4000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Deque<String> FRAME_BUF = new ArrayDeque<>();
    private static final Deque<String> EVENT_BUF = new ArrayDeque<>();
    private static long tick;
    private static String lastModules = "";

    private ActionRecorder() {
    }

    /** Extra key (Controls, "Kelpie"): saves a report like {@code /bug}, without a note. */
    static final String REPORT_KEY = "Save Bug Report";

    public static void init() {
        io.github.bogdanvelicu.kelpie.config.KeybindManager.register(REPORT_KEY);
        initFeedback();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> {
            dispatcher.register(ClientCommands.literal("bug")
                    .executes(c -> dumpAndReport(""))
                    .then(ClientCommands.argument("note", StringArgumentType.greedyString())
                            .executes(c -> dumpAndReport(StringArgumentType.getString(c, "note")))));
            dispatcher.register(ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("stats")
                    .executes(c -> showStats(1))
                    .then(ClientCommands.argument("days", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 14))
                            .executes(c -> showStats(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "days"))))));
            dispatcher.register(ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("bug")
                    .executes(c -> dumpAndReport(""))
                    .then(ClientCommands.argument("note", StringArgumentType.greedyString())
                            .executes(c -> dumpAndReport(StringArgumentType.getString(c, "note"))))));
        });
        // In a menu the key never reaches the world's key handling: catch it on the screen, so a report can hold the
        // open menu (what a macro that uses it needs).
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
                    if (io.github.bogdanvelicu.kelpie.config.KeybindManager.matches(REPORT_KEY, event)) {
                        dumpAndReport("");
                        return false;
                    }
                    return true;
                });
            }
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) {
                event("chat", message.getString());
                // What clicking the line would do: macros that click chat (Garry's teleport) are built from these.
                java.util.List<String> cmds = new java.util.ArrayList<>();
                clickCommands(message, cmds);
                for (String c : cmds) {
                    event("chat-click", c);
                }
            }
        });
    }

    /** The commands behind the clickable parts of {@code c}, in order. */
    static void clickCommands(net.minecraft.network.chat.Component c, java.util.List<String> out) {
        if (c.getStyle().getClickEvent() instanceof ClickEvent.RunCommand rc) {
            out.add("run " + rc.command());
        } else if (c.getStyle().getClickEvent() instanceof ClickEvent.SuggestCommand sc) {
            out.add("suggest " + sc.command());
        }
        for (net.minecraft.network.chat.Component s : c.getSiblings()) {
            clickCommands(s, out);
        }
    }

    /** The open menu, slot by slot (name and lore), for building macros that use it; empty when none is open. */
    private static java.util.List<String> menuLines() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.isOpen()) {
            return out;
        }
        out.add("== open menu: " + io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.title() + " ==");
        int n = io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.containerSize();
        for (int i = 0; i < n; i++) {
            if (io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.item(i).isEmpty()) {
                continue;
            }
            String name = io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.name(i);
            if (name.isBlank() || name.equals(" ")) {
                continue; // glass panes
            }
            out.add(i + ": " + name);
            for (String l : io.github.bogdanvelicu.kelpie.util.container.ContainerUtil.lore(i)) {
                out.add("    " + l);
            }
        }
        out.add("");
        return out;
    }

    /** {@code /kelpie stats [days]}: the outcome records summed up, in chat. */
    private static int showStats(int days) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return 0;
        }
        io.github.bogdanvelicu.kelpie.util.feedback.Attempts.flush();
        List<String> lines = io.github.bogdanvelicu.kelpie.util.feedback.AttemptStats.summarise(
                io.github.bogdanvelicu.kelpie.util.feedback.AttemptStats.read(Kelpie.DIR.resolve("attempts"), days, java.time.LocalDate.now()));
        mc.player.sendSystemMessage(Component.literal("§d[Kelpie] §fLast " + days + (days == 1 ? " day" : " days") + ":"));
        for (String l : lines) {
            mc.player.sendSystemMessage(Component.literal("§7  " + l));
        }
        for (String f : io.github.bogdanvelicu.kelpie.util.feedback.AttemptStats.newestReports(Kelpie.DIR.resolve("bugs").resolve("auto"), 3)) {
            Path file = Kelpie.DIR.resolve("bugs").resolve("auto").resolve(f);
            mc.player.sendSystemMessage(Component.literal("§7  auto report: §n" + f)
                    .withStyle(Style.EMPTY.withClickEvent(new ClickEvent.OpenFile(file.toAbsolutePath().toString()))));
        }
        return 1;
    }

    /** Outcome records and the automatic reports (see {@code util.feedback}). */
    private static void initFeedback() {
        String build = FabricLoader.getInstance().getModContainer(Kelpie.MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
        io.github.bogdanvelicu.kelpie.util.feedback.Attempts.init(Kelpie.DIR.resolve("attempts"), build, () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) {
                return new io.github.bogdanvelicu.kelpie.util.feedback.Attempts.Where(null, null);
            }
            var b = mc.player.blockPosition();
            return new io.github.bogdanvelicu.kelpie.util.feedback.Attempts.Where(HypixelUtil.area(),
                    new int[] {b.getX(), b.getY(), b.getZ()});
        });
        io.github.bogdanvelicu.kelpie.util.feedback.Incidents.writer(note -> {
            try {
                return dump(note, Kelpie.DIR.resolve("bugs").resolve("auto")).getFileName().toString();
            } catch (IOException e) {
                Kelpie.LOGGER.warn("Automatic report failed: {}", e.toString());
                return null;
            }
        });
        io.github.bogdanvelicu.kelpie.util.event.WorldListener.onChange(
                () -> io.github.bogdanvelicu.kelpie.util.feedback.Attempts.abandonAll("world change"));
    }

    /** The client tick count the report uses ("t" numbers). */
    public static long currentTick() {
        return tick;
    }

    /** A decision or notable event from {@code source}. Any thread. */
    public static void event(String source, String message) {
        String line = LocalTime.now().format(TIME) + " t" + tick + " [" + source + "] " + message;
        synchronized (EVENT_BUF) {
            EVENT_BUF.addLast(line);
            while (EVENT_BUF.size() > EVENTS) {
                EVENT_BUF.removeFirst();
            }
        }
    }

    private static final java.util.Map<String, String> LAST = new java.util.HashMap<>();

    /** Records {@code value} under {@code key} only when it differs from the last value seen (state changes). */
    public static void changed(String source, String key, Object value) {
        String v = String.valueOf(value);
        String k = source + "/" + key;
        String old;
        synchronized (LAST) {
            old = LAST.put(k, v);
        }
        if (!v.equals(old)) {
            event(source, key + ": " + (old == null ? "" : old + " -> ") + v);
        }
    }

    /** One frame per client tick; called at the end of the tick, after modules and the rotation manager ran. */
    public static void tick() {
        tick++;
        if (io.github.bogdanvelicu.kelpie.config.KeybindManager.consumeClick(REPORT_KEY)) {
            dumpAndReport("");
        }
        MiningTrace.tick();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        String modules = enabledModules();
        if (!modules.equals(lastModules)) {
            event("modules", modules.isEmpty() ? "none enabled" : modules);
            lastModules = modules;
        }
        if (p == null) {
            return;
        }
        RotationManager.DebugState rot = RotationManager.debugState();
        String line = String.format(Locale.ROOT, "t%d %.2f %.2f %.2f yaw %.1f pitch %.1f %s%s slot %d | %s | %s%s",
                tick, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(),
                p.onGround() ? "ground" : "air", p.isInWater() ? " water" : p.onClimbable() ? " climb" : "",
                p.getInventory().getSelectedSlot(),
                InputManager.heldSummary(),
                rot == null ? "camera free" : "camera " + rot.owner() + ": " + rot.description(),
                mc.gui.screen() == null ? "" : " | screen " + mc.gui.screen().getClass().getSimpleName());
        synchronized (FRAME_BUF) {
            FRAME_BUF.addLast(line);
            while (FRAME_BUF.size() > FRAMES) {
                FRAME_BUF.removeFirst();
            }
        }
    }

    private static int dumpAndReport(String note) {
        Minecraft mc = Minecraft.getInstance();
        try {
            Path file = dump(note);
            Component msg = Component.literal("§d[Kelpie] §fBug report saved: §n" + file.getFileName())
                    .withStyle(Style.EMPTY.withClickEvent(new ClickEvent.OpenFile(file.toAbsolutePath().toString())));
            if (mc.player != null) {
                mc.player.sendSystemMessage(msg);
            }
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Bug report failed: {}", e.toString());
            if (mc.player != null) {
                mc.player.sendSystemMessage(Component.literal("§c[Kelpie] Bug report failed: " + e.getMessage()));
            }
        }
        return 1;
    }

    /** Writes the report into {@code Kelpie/bugs} and returns its path. */
    public static Path dump(String note) throws IOException {
        return dump(note, Kelpie.DIR.resolve("bugs"));
    }

    /** Writes the report into {@code dir} and returns its path. */
    public static Path dump(String note, Path dir) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        List<String> out = new ArrayList<>();
        out.add("Kelpie bug report " + LocalDateTime.now());
        out.add("note: " + (note == null || note.isBlank() ? "(none)" : note));
        out.add("version: " + FabricLoader.getInstance().getModContainer(Kelpie.MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?"));
        out.add("area: " + HypixelUtil.area() + "  mana: " + ManaTracker.mana() + "/" + ManaTracker.max());
        if (mc.player != null) {
            out.add(String.format(Locale.ROOT, "player: %.2f %.2f %.2f yaw %.1f pitch %.1f",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot()));
        }
        out.add("");
        out.add("== modules in use and settings ==");
        // Enabled modules, modules switched off within the recorded events (a report is often filed right after
        // stopping a macro), and the modules whose settings those share.
        java.util.LinkedHashSet<Module> listed = new java.util.LinkedHashSet<>();
        List<String> events;
        synchronized (EVENT_BUF) {
            events = new ArrayList<>(EVENT_BUF);
        }
        for (Module m : ModuleManager.getModules()) {
            String off = "[module] " + m.getName() + " disabled";
            if (m.isEnabled() || events.stream().anyMatch(e -> e.contains(off))) {
                listed.add(m);
                if (m.sharedSettings() != null) {
                    listed.add(m.sharedSettings());
                }
            }
        }
        for (Module m : listed) {
            out.add(m.getName() + (m.isEnabled() ? "" : " (off)"));
            for (Setting<?> s : m.getSettings()) {
                out.add("    " + s.getName() + " = " + s.get());
            }
        }
        out.add("");
        try {
            out.addAll(menuLines());
        } catch (RuntimeException e) {
            out.add("== open menu: failed: " + e + " ==");
        }
        out.add("== tab list (player entries left out) ==");
        try {
            out.addAll(io.github.bogdanvelicu.kelpie.util.hypixel.TabWidgets.current());
        } catch (RuntimeException e) {
            out.add("failed: " + e);
        }
        out.add("");
        out.add("== events, oldest first (t = client tick) ==");
        synchronized (EVENT_BUF) {
            out.addAll(EVENT_BUF);
        }
        out.add("");
        out.add("== ticks, oldest first: position, camera, ground/air, hotbar | keys held (by whom) | camera owner ==");
        synchronized (FRAME_BUF) {
            out.addAll(FRAME_BUF);
        }
        out.add("");
        try {
            out.addAll(io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.reportLines(mc.player));
        } catch (RuntimeException e) {
            out.add("== mining event: failed: " + e + " ==");
        }
        if (mc.player != null) {
            out.add("");
            try {
                out.addAll(io.github.bogdanvelicu.kelpie.util.path.ReportSnapshot.sections(mc.player));
            } catch (RuntimeException e) {
                out.add("== replay: failed: " + e + " ==");
            }
        }
        Path file = dir.resolve("bug-" + LocalDateTime.now().format(FILE) + ".txt");
        Files.createDirectories(file.getParent());
        Files.write(file, out, StandardCharsets.UTF_8);
        DebugLog.log("bug", "report saved to " + file);
        return file;
    }

    private static String enabledModules() {
        StringBuilder sb = new StringBuilder();
        for (Module m : ModuleManager.getModules()) {
            if (m.isEnabled()) {
                sb.append(sb.isEmpty() ? "" : ", ").append(m.getName());
            }
        }
        return sb.toString();
    }
}
