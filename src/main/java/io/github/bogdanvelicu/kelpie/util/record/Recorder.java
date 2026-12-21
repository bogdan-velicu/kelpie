package io.github.bogdanvelicu.kelpie.util.record;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;

/**
 * {@code /kelpie record}: writes down where mobs appear and die, where the player goes and which items they gain, for
 * working out a new feature from real play. One file per world in {@code Kelpie/recordings/}; docs/RECORDING.md has the
 * format. No chat and no other players. Nothing leaves the computer. Client thread, except the file writing.
 */
public final class Recorder {
    /** Mobs and the inventory are looked at every this many ticks. */
    private static final int LOOK_EVERY = 5;
    private static final int WRITE_EVERY = 20;
    /** A recording somebody forgot about ends after this long. */
    private static final int LONGEST_HOURS = 4;
    private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Kelpie recorder");
        t.setDaemon(true);
        return t;
    });
    private static final StringBuilder PENDING = new StringBuilder();

    /** The name while recording, also between two worlds; null when not recording. */
    private static String name;
    private static long nameSince;
    /** The recording of this world; null between worlds. */
    private static RecordingLog log;
    private static Path file;
    private static long began;
    private static int ticks;
    /** Mobs that died in the worlds before this one. */
    private static int deathsBefore;

    private Recorder() {
    }

    public static void init() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal(Kelpie.COMMAND).then(ClientCommands.literal("record")
                        .executes(c -> status())
                        .then(ClientCommands.literal("start")
                                .executes(c -> start("recording"))
                                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                        .executes(c -> start(StringArgumentType.getString(c, "name")))))
                        .then(ClientCommands.literal("stop").executes(c -> stop()))
                        .then(ClientCommands.literal("note")
                                .then(ClientCommands.argument("text", StringArgumentType.greedyString())
                                        .executes(c -> note(StringArgumentType.getString(c, "text"))))))));
        ClientReceiveMessageEvents.GAME.register(Recorder::message);
        // Another mod may hide the sack message from chat; the items are gained all the same.
        ClientReceiveMessageEvents.GAME_CANCELED.register(Recorder::message);
        WorldListener.onChange(() -> close("world change"));
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            name = null;
            close("game closed");
            flush();
        });
    }

    /** Starts recording under {@code wanted}; the file begins with the next tick. */
    public static int start(String wanted) {
        if (name != null) {
            say("§cAlready recording §f" + name + "§c. §7/" + Kelpie.COMMAND + " record stop§c ends it.");
            return 0;
        }
        String safe = wanted.strip().replaceAll("[^A-Za-z0-9_-]+", "-");
        name = safe.isEmpty() || safe.equals("-") ? "recording" : safe;
        nameSince = Clock.now();
        deathsBefore = 0;
        file = null;
        say("§fRecording §b" + name + "§f: mobs, your path and the items you gain. §7/" + Kelpie.COMMAND
                + " record note <text>§f marks a moment, §7/" + Kelpie.COMMAND + " record stop§f ends it.");
        return 1;
    }

    public static int stop() {
        if (name == null) {
            say("§7Not recording.");
            return 0;
        }
        name = null;
        close("stopped");
        say(file == null ? "§7Stopped before anything was recorded."
                : "§fRecording saved: §b" + file.getFileName() + "§f. Mobs that died: " + deathsBefore + ".");
        return 1;
    }

    private static int status() {
        if (name == null) {
            say("§7Not recording. /" + Kelpie.COMMAND + " record start <name>");
        } else {
            say("§fRecording §b" + name + "§f for " + (Clock.now() - nameSince) / 60_000 + " min. Mobs that died: "
                    + (deathsBefore + (log == null ? 0 : log.deaths())) + ".");
        }
        return 1;
    }

    private static int note(String text) {
        if (log == null) {
            say("§7Not recording.");
            return 0;
        }
        log.note(now(), text);
        say("§fNoted.");
        return 1;
    }

    /** The file being written, or the last one written; null before the first. */
    public static Path file() {
        return file;
    }

    /** End of every client tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (name == null || p == null || mc.level == null) {
            return;
        }
        if (log == null) {
            open();
        }
        long t = now();
        ticks++;
        log.place(t, HypixelUtil.area(), HypixelUtil.subArea());
        log.player(t, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
        if (mc.gui.screen() != null) {
            log.forgetInventory();
        }
        if (ticks % LOOK_EVERY == 0) {
            log.mobs(t, p.getX(), p.getY(), p.getZ(), sightings());
            if (mc.gui.screen() == null) {
                log.inventory(t, inventory(p));
            }
        }
        if (ticks % WRITE_EVERY == 0) {
            save();
        }
        if (Clock.now() - nameSince > TimeUnit.HOURS.toMillis(LONGEST_HOURS)) {
            say("§eStill recording after " + LONGEST_HOURS + " hours, so it ends here.");
            stop();
        }
    }

    private static List<RecordingLog.Sighting> sightings() {
        List<String> players = new ArrayList<>();
        for (Entity e : EntityUtil.players()) {
            if (!EntityUtil.isNpcPlayer(e)) {
                players.add(EntityUtil.name(e));
            }
        }
        List<RecordingLog.Sighting> out = new ArrayList<>();
        for (ArmorStand stand : EntityUtil.armorStands()) {
            MobTag tag = MobTag.parse(EntityUtil.name(stand));
            if (tag == null || tag.belongsTo(players)) {
                continue;
            }
            Entity body = EntityUtil.bodyUnder(stand);
            boolean dying = body != stand && body instanceof LivingEntity l && l.isDeadOrDying();
            out.add(new RecordingLog.Sighting(stand.getId(), tag, body.getType().toShortString(),
                    body.getX(), body.getY(), body.getZ(), dying));
        }
        return out;
    }

    private static Map<String, Integer> inventory(LocalPlayer p) {
        Map<String, Integer> out = new HashMap<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty()) {
                String id = ItemUtil.skyblockId(s);
                out.merge(id.isEmpty() ? BuiltInRegistries.ITEM.getKey(s.getItem()).toString() : id, s.getCount(), Integer::sum);
            }
        }
        return out;
    }

    private static void message(Component message, boolean overlay) {
        if (log != null && !overlay && SackMessage.matches(HypixelUtil.strip(message.getString()))) {
            Set<String> hover = new LinkedHashSet<>(); // several parts of the line carry the same text
            hoverTexts(message, hover);
            log.sacks(now(), SackMessage.items(hover));
        }
    }

    private static void hoverTexts(Component c, Set<String> out) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText h) {
            out.add(HypixelUtil.strip(h.value().getString()));
        }
        for (Component s : c.getSiblings()) {
            hoverTexts(s, out);
        }
    }

    private static long now() {
        return Clock.now() - began;
    }

    private static void open() {
        LocalDateTime at = LocalDateTime.now();
        Path dir = Kelpie.DIR.resolve("recordings");
        String base = name + "-" + at.format(FILE);
        file = dir.resolve(base + ".jsonl");
        for (int i = 2; Files.exists(file); i++) {
            file = dir.resolve(base + "-" + i + ".jsonl");
        }
        began = Clock.now();
        ticks = 0;
        PENDING.setLength(0);
        log = new RecordingLog(l -> PENDING.append(l).append('\n'));
        log.start(name, FabricLoader.getInstance().getModContainer(Kelpie.MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?"),
                SharedConstants.getCurrentVersion().name(), at.truncatedTo(ChronoUnit.SECONDS).toString());
        save();
    }

    private static void close(String why) {
        if (log != null) {
            log.stop(now(), why);
            deathsBefore += log.deaths();
            save();
            log = null;
        }
    }

    private static void save() {
        if (PENDING.isEmpty()) {
            return;
        }
        String text = PENDING.toString();
        PENDING.setLength(0);
        Path to = file;
        DISK.execute(() -> {
            try {
                Files.createDirectories(to.getParent());
                Files.writeString(to, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                Kelpie.LOGGER.warn("Recording not written: {}", e.toString());
                Minecraft.getInstance().execute(() -> failed(to));
            }
        });
    }

    private static void failed(Path to) {
        if (name != null && to.equals(file)) {
            name = null;
            log = null;
            say("§cThe recording could not be written, so it stopped. The game's log says why.");
        }
    }

    /** Waits until everything so far is on disk (shutdown, tests). */
    public static void flush() {
        CountDownLatch done = new CountDownLatch(1);
        DISK.execute(done::countDown);
        try {
            if (!done.await(5, TimeUnit.SECONDS)) {
                Kelpie.LOGGER.warn("Recording: the disk is slow, the end may be missing");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void say(String s) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            p.sendSystemMessage(Component.literal("§d[Kelpie] " + s));
        }
    }
}
