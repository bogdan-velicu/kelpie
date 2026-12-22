package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.crimson.dojo.DojoMacro;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dojo Macro in staged tests on a stone platform: the sidebar is pretended, the mobs, targets, blocks and walls are
 * real, and the server side judges. No points are kept: that part only Hypixel has.
 */
public class DojoGameTest implements FabricClientGameTest {
    private static final int FLOOR = 149;
    private static final int FEET = FLOOR + 1;
    private static final int RADIUS = 15;

    /** What the player hit (server side): the helmet, and what was in hand. */
    private static final List<String[]> HITS = new ArrayList<>();
    private static volatile boolean hitsVanish;

    private ClientGameTestContext context;
    private TestServerContext server;
    private DojoMacro macro;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("dojo")) {
            return;
        }
        this.context = context;
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!level.isClientSide() && entity instanceof LivingEntity e) {
                HITS.add(new String[]{id(e.getItemBySlot(EquipmentSlot.HEAD)), id(player.getMainHandItem())});
                if (hitsVanish) {
                    e.discard();
                }
            }
            return InteractionResult.PASS;
        });
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            server = world.getServer();
            for (String c : List.of("difficulty easy", "gamemode survival @p", "time set midnight", "gamerule minecraft:spawn_mobs false",
                    "effect give @p minecraft:resistance infinite 255 true", "effect give @p minecraft:saturation infinite 1 true")) {
                server.runCommand(c);
            }
            macro = context.computeOnClient(mc -> ModuleManager.get(DojoMacro.class));
            control();
            discipline();
            force();
            mastery();
            swiftness();
            stamina();
            tenacity();
            check(context.computeOnClient(mc -> macro.isEnabled()), "the macro switched itself off");
        } finally {
            context.runOnClient(mc -> {
                HypixelUtil.overrideSidebarForTest(null);
                if (macro != null) {
                    macro.setEnabled(false);
                }
            });
        }
        int ping = io.github.bogdanvelicu.kelpie.util.client.PingMeter.measuredMs();
        if (ping < 0) {
            throw new AssertionError("the server answered no ping");
        }
        System.out.println("[gametest] dojo ping measured: " + ping + " ms");
        System.out.println("[gametest] dojo PASS");
    }

    // ------------------------------------------------------------------ the tests

    /** A skeleton walks round the player, a dead one stands about, and the player is knocked away once. */
    private void control() {
        begin("Control");
        summon("wither_skeleton", 8, 0, "NoAI:1b,Tags:[\"round\"]");
        summon("wither_skeleton", 3, 3, "NoAI:1b,equipment:{head:{id:\"minecraft:redstone_block\",count:1}}");
        int on = 0, seen = 0;
        StringBuilder missed = new StringBuilder();
        for (int t = 0; t < 300; t++) {
            double a = t * 0.2 / 8;
            onServer((level, p) -> tagged(level, "round").forEach(e -> e.setPos(0.5 + 8 * Math.cos(a), FEET, 0.5 + 8 * Math.sin(a))));
            if (t == 150) {
                onServer((level, p) -> {
                    p.setDeltaMovement(0.7, 0.36, 0.2);
                    p.connection.send(new ClientboundSetEntityMotionPacket(p));
                });
            }
            context.waitTick();
            if (t > 40) {
                seen++;
                double off = server.computeOnServer(s -> {
                    ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
                    Vec3 eye = p.getEyePosition();
                    var box = tagged(p.level(), "round").getFirst().getBoundingBox();
                    if (box.clip(eye, eye.add(p.getLookAngle().scale(30))).isPresent()) {
                        return 0.0;
                    }
                    Vec3 to = box.getCenter().subtract(eye);
                    return net.minecraft.util.Mth.wrapDegrees(Math.toDegrees(Math.atan2(-to.x, to.z)) - p.getYRot());
                });
                on += off == 0 ? 1 : 0;
                if (off != 0) {
                    missed.append(' ').append(t).append(String.format(java.util.Locale.ROOT, ":%.1f", off));
                }
            }
        }
        System.out.println("[gametest] dojo control: on the skeleton " + on + " of " + seen + " ticks; missed (tick:degrees)" + missed);
        check(on >= seen * 0.9, "Control: on the skeleton only " + on + " of " + seen + " ticks");
        check(offMiddle() < 1.6, "Control: " + offMiddle() + " blocks from the middle after a knock");
        // The chat ends it while the sidebar still shows it.
        onServer((level, p) -> p.sendSystemMessage(Component.literal("§a§lCHALLENGE COMPLETED")));
        context.waitTicks(5);
        checkIdle("Control");
    }

    /** Zombies of all four kinds walk in, the swords are in an unusual order. */
    private void discipline() {
        hitsVanish = true;
        begin("Discipline", "golden_sword", "air", "wooden_sword", "diamond_sword", "iron_sword");
        String[] helmets = {"leather_helmet", "iron_helmet", "golden_helmet", "diamond_helmet"};
        int zombies = 12;
        for (int i = 0; i < zombies; i++) {
            double a = i * 2 * Math.PI / zombies * 5;
            zombie(9 * Math.cos(a), 9 * Math.sin(a), helmets[i % 4]);
        }
        waitUntil(600, () -> hits().size() >= zombies);
        List<String[]> hits = hits();
        int wrong = 0;
        for (String[] h : hits) {
            String want = h[0].equals("leather_helmet") ? "wooden_sword" : h[0].replace("helmet", "sword");
            wrong += want.equals(h[1]) ? 0 : 1;
        }
        System.out.println("[gametest] dojo discipline: " + hits.size() + " of " + zombies + " hit, " + wrong + " with the wrong sword");
        check(hits.size() == zombies, "Discipline: hit " + hits.size() + " of " + zombies);
        check(wrong == 0, "Discipline: " + wrong + " hits with the wrong sword");
        end("Discipline");
    }

    /** Zombies walk in, a third of them with the helmet that costs points. */
    private void force() {
        hitsVanish = false;
        begin("Force", "stick");
        for (int i = 0; i < 9; i++) {
            double a = i * 2 * Math.PI / 9 * 2;
            zombie(7 * Math.cos(a), 7 * Math.sin(a), i % 3 == 0 ? "leather_helmet" : "iron_helmet");
        }
        context.waitTicks(400);
        List<String[]> hits = hits();
        long bad = hits.stream().filter(h -> h[0].equals("leather_helmet")).count();
        System.out.println("[gametest] dojo force: " + hits.size() + " hits, " + bad + " on the wrong ones");
        check(hits.size() >= 10, "Force: only " + hits.size() + " hits");
        check(bad == 0, "Force: " + bad + " hits on zombies that cost points");
        end("Force");
    }

    /** Three targets count down; the server notes how much was left when an arrow arrived. */
    private void mastery() {
        begin("Mastery", "stick", "bow", "arrow");
        server.runCommand("give @p minecraft:arrow 64");
        int[][] at = {{12, 3, 0}, {-9, 5, 9}, {0, 1, -14}};
        int[] left = {4000, 6000, 8000};
        List<Integer> hitWith = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            BlockPos wool = new BlockPos(at[i][0], FEET + at[i][1], at[i][2]);
            server.runCommand("setblock " + xyz(wool) + " minecraft:lime_wool");
            server.runCommand("summon minecraft:armor_stand " + (wool.getX() + 0.5) + " " + (wool.getY() + 1.2) + " " + (wool.getZ() + 0.5)
                    + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"dojo\",\"target" + i + "\"]}");
        }
        for (int t = 0; t < 180; t++) {
            int now = t * 50;
            onServer((level, p) -> {
                for (int i = 0; i < 3; i++) {
                    int ms = left[i] - now;
                    BlockPos wool = new BlockPos(at[i][0], FEET + at[i][1], at[i][2]);
                    for (Entity e : tagged(level, "target" + i)) {
                        boolean struck = !level.getEntitiesOfClass(AbstractArrow.class, new net.minecraft.world.phys.AABB(wool).inflate(0.1),
                                x -> true).isEmpty();
                        if (struck) {
                            hitWith.add(ms);
                        }
                        if (struck || ms <= 0) {
                            e.discard();
                            level.removeBlock(wool, false);
                        } else {
                            e.setCustomName(Component.literal("§e" + ms / 1000 + ":" + String.format("%03d", ms % 1000)));
                        }
                    }
                }
            });
            context.waitTick();
        }
        System.out.println("[gametest] dojo mastery: hit with " + hitWith + " ms left");
        check(hitWith.size() == 3, "Mastery: hit " + hitWith.size() + " of 3");
        check(hitWith.stream().allMatch(ms -> ms < 700), "Mastery: hit too early: " + hitWith);
        end("Mastery");
    }

    /** A course of lime blocks over nothing, each appearing when the one before is reached. */
    private void swiftness() {
        int[][] course = {{0, 0, 0}, {3, 0, 0}, {5, 1, 2}, {5, 1, 5}, {2, 0, 6}, {-1, 1, 6}, {-1, 1, 3}, {-3, 0, 1}, {-6, 0, 1}};
        int y = FEET + 20;
        begin("Swiftness");
        onServer((level, p) -> {
            level.setBlockAndUpdate(new BlockPos(0, y, 0), wool("white"));
            p.teleportTo(0.5, y + 1, 0.5);
        });
        int reached = 0;
        for (int t = 0; t < 600 && reached < course.length - 1; t++) {
            int next = reached + 1;
            BlockPos to = new BlockPos(course[next][0], y + course[next][1], course[next][2]);
            BlockPos from = new BlockPos(course[reached][0], y + course[reached][1], course[reached][2]);
            boolean there = server.computeOnServer(s -> {
                ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
                if (p.level().getBlockState(to).isAir()) {
                    p.level().setBlockAndUpdate(to, wool("lime"));
                }
                boolean on = p.onGround() && p.getOnPos().equals(to);
                if (on) {
                    p.level().setBlockAndUpdate(to, wool("red"));
                    p.level().removeBlock(from, false);
                }
                return on;
            });
            reached += there ? 1 : 0;
            context.waitTick();
            check(playerY() > y - 2, "Swiftness: fell after block " + reached + " of " + (course.length - 1));
        }
        System.out.println("[gametest] dojo swiftness: reached " + reached + " of " + (course.length - 1));
        check(reached == course.length - 1, "Swiftness: reached " + reached + " of " + (course.length - 1));
        end("Swiftness");
        server.runCommand("fill -8 " + y + " -2 8 " + (y + 2) + " 8 minecraft:air");
    }

    /** Two walls one after the other, from different sides. */
    private void stamina() {
        begin("Stamina");
        // One across x with its hole at z 4, then one across z with its hole at x -5.
        int bad = wall(true, 14, -1, 4, 3) + wall(false, -14, 1, -5, 4);
        System.out.println("[gametest] dojo stamina: " + bad + " ticks inside a wall");
        check(bad == 0, "Stamina: " + bad + " ticks inside a wall");
        end("Stamina");
    }

    private int wall(boolean acrossX, int from, int direction, int hole, int every) {
        int bad = 0;
        for (int at = from; Math.abs(at) <= 14; at += direction) {
            int place = at;
            onServer((level, p) -> {
                for (int j = -10; j <= 10; j++) {
                    for (int h = 0; h < 4; h++) {
                        int was = place - direction;
                        if (Math.abs(was) <= 14) {
                            level.removeBlock(new BlockPos(acrossX ? was : j, FEET + h, acrossX ? j : was), false);
                        }
                        if (j != hole || h > 1) {
                            level.setBlockAndUpdate(new BlockPos(acrossX ? place : j, FEET + h, acrossX ? j : place),
                                    net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                        }
                    }
                }
            });
            for (int t = 0; t < every; t++) {
                context.waitTick();
                bad += server.computeOnServer(s -> {
                    ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
                    return !p.level().noCollision(p, p.getBoundingBox().deflate(0.05));
                }) ? 1 : 0;
            }
        }
        int last = 14 * direction;
        server.runCommand(acrossX ? "fill " + last + " " + FEET + " -10 " + last + " " + (FEET + 3) + " 10 minecraft:air"
                : "fill -10 " + FEET + " " + last + " 10 " + (FEET + 3) + " " + last + " minecraft:air");
        return bad;
    }

    /** Fireballs at the player, one after the other. */
    private void tenacity() {
        begin("Tenacity");
        double nearest = Double.MAX_VALUE;
        for (int shot = 0; shot < 4; shot++) {
            Vec3 from = new Vec3(12.5, FEET + 14, 0.5);
            Vec3 player = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().position());
            Vec3 v = player.subtract(from).normalize().scale(0.5);
            server.runCommand(String.format(java.util.Locale.ROOT, "summon minecraft:fireball %.2f %.2f %.2f "
                    + "{Tags:[\"dojo\"],ExplosionPower:0b,acceleration_power:0.0d,Motion:[%.3fd,%.3fd,%.3fd]}",
                    from.x, from.y, from.z, v.x, v.y, v.z));
            Vec3 last = null;
            for (int t = 0; t < 70; t++) {
                context.waitTick();
                Vec3 now = server.computeOnServer(s -> {
                    var balls = s.overworld().getEntitiesOfClass(net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball.class,
                            new net.minecraft.world.phys.AABB(-40, FEET - 10, -40, 40, FEET + 40, 40), x -> true);
                    return balls.isEmpty() ? null : balls.getFirst().position();
                });
                if (now == null && last != null) {
                    break;
                }
                last = now;
            }
            check(last != null, "Tenacity: the fireball was not there");
            Vec3 at = last;
            nearest = Math.min(nearest, server.computeOnServer(s -> {
                Vec3 p = s.getPlayerList().getPlayers().getFirst().position();
                return Math.hypot(p.x - at.x, p.z - at.z);
            }));
        }
        System.out.println("[gametest] dojo tenacity: nearest fireball " + nearest + " blocks");
        check(nearest > 1.8, "Tenacity: a fireball came down " + nearest + " blocks away");
        end("Tenacity");
    }

    // ------------------------------------------------------------------ staging

    /** Clears the platform, puts the player in its middle with {@code hotbar}, and starts {@code test} on the sidebar. */
    private void begin(String test, String... hotbar) {
        server.runCommand("kill @e[type=!minecraft:player]");
        server.runCommand("fill -" + RADIUS + " " + FEET + " -" + RADIUS + " " + RADIUS + " " + (FEET + 8) + " " + RADIUS + " minecraft:air");
        server.runCommand("fill -" + RADIUS + " " + FLOOR + " -" + RADIUS + " " + RADIUS + " " + FLOOR + " " + RADIUS + " minecraft:stone");
        server.runCommand("clear @p");
        for (int i = 0; i < hotbar.length; i++) {
            server.runCommand("item replace entity @p hotbar." + i + " with minecraft:" + hotbar[i]);
        }
        server.runCommand("tp @p 0.5 " + FEET + " 0.5 0 0");
        context.waitTicks(10);
        HITS.clear();
        context.runOnClient(mc -> {
            macro.setEnabled(true);
            HypixelUtil.overrideSidebarForTest(List.of("12/22/26", "Dojo Ar\ud83d\udd2eena", "Challenge: " + test, "Points: 1,234"));
        });
        if (!test.equals("Swiftness")) {
            waitUntil(80, () -> context.computeOnClient(mc -> macro.state()) == DojoMacro.State.PLAY);
            check(context.computeOnClient(mc -> macro.state()) == DojoMacro.State.PLAY, test + ": does not play it");
        }
    }

    /** The sidebar goes away: the macro has to let go. */
    private void end(String test) {
        context.runOnClient(mc -> HypixelUtil.overrideSidebarForTest(List.of("12/22/26", "Dojo")));
        context.waitTicks(50);
        checkIdle(test);
    }

    private void checkIdle(String test) {
        String state = context.computeOnClient(mc -> macro.state() + "|" + InputManager.holdsAny(macro) + "|" + RotationManager.isBusy() + "|"
                + macro.lastMessage());
        check(state.startsWith("WAIT|false|false|"), test + ": after the end " + state);
        check(state.contains("1,234 points (rank S)"), test + ": tells " + state);
    }

    private void zombie(double dx, double dz, String helmet) {
        summon("zombie", dx, dz, "PersistenceRequired:1b,IsBaby:0b,CanPickUpLoot:0b,equipment:{head:{id:\"minecraft:" + helmet + "\",count:1}}");
    }

    private void summon(String type, double dx, double dz, String data) {
        server.runCommand(String.format(java.util.Locale.ROOT, "summon minecraft:%s %.2f %d %.2f {%s}", type, 0.5 + dx, FEET, 0.5 + dz, data));
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player);
    }

    private void onServer(OnServer what) {
        server.runOnServer(s -> {
            ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
            what.run(p.level(), p);
        });
    }

    private static List<Entity> tagged(ServerLevel level, String tag) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e.entityTags().contains(tag)) {
                out.add(e);
            }
        }
        return out;
    }

    private List<String[]> hits() {
        return server.computeOnServer(s -> List.copyOf(HITS));
    }

    private double offMiddle() {
        return context.computeOnClient(mc -> Math.hypot(mc.player.getX() - 0.5, mc.player.getZ() - 0.5));
    }

    private double playerY() {
        return context.computeOnClient(mc -> mc.player.getY());
    }

    private void waitUntil(int ticks, java.util.function.BooleanSupplier done) {
        for (int t = 0; t < ticks && !done.getAsBoolean(); t += 5) {
            context.waitTicks(5);
        }
    }

    private static net.minecraft.world.level.block.state.BlockState wool(String colour) {
        return BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(colour + "_wool")).defaultBlockState();
    }

    private static String id(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    private static String xyz(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
