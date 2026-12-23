package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.combat.MobFarm;
import io.github.bogdanvelicu.kelpie.modules.common.WeaponChoice;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.EntityHitResult;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mob Farm in a real world: mobs with a SkyBlock nametag around the player, killed with a sword, a bow and a shortbow,
 * each told from its lore. Without a weapon it does not start. With nothing left to kill it goes round the places
 * without stopping, and finds one that appears.
 */
public class MobFarmGameTest implements FabricClientGameTest {
    /** Shortbow shots the test server fired. */
    private static final AtomicInteger SHOTS = new AtomicInteger();
    /** Those of them that hit. */
    private static final AtomicInteger HITS = new AtomicInteger();
    /** Hits on mobs somebody else hunts. */
    private static final AtomicInteger HUNTED_HITS = new AtomicInteger();
    private static boolean moving;
    private static boolean registered;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("combat")) {
            return;
        }
        listen();
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            MobFarm farm = context.computeOnClient(mc -> ModuleManager.get(MobFarm.class));
            noWeapon(context, world, farm);
            sword(context, world, farm);
            hunted(context, world, farm);
            round(context, world, farm);
            bow(context, world, farm);
            shortbow(context, world, farm);
            enderman(context, world, farm);
        } finally {
            moving = false;
        }
    }

    /** Makes the "moving" mobs walk to and fro, and shoots where a left click with a shortbow misses every entity. */
    private static void listen() {
        if (registered) {
            return;
        }
        registered = true;
        // As Hypixel does for a mob somebody hunts: a warning to whoever else hits it.
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((e, source, base, taken, blocked) -> {
            if (e.entityTags().contains("hunted") && source.getEntity() instanceof ServerPlayer sp) {
                HUNTED_HITS.incrementAndGet();
                sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "Some_Hunter is currently Hunting this monster with a Huntaxe. Don't kill it!"));
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (!moving) {
                return;
            }
            double dz = s.getTickCount() / 40 % 2 == 0 ? 0.15 : -0.15;
            for (Entity e : s.overworld().getEntities(EntityTypeTest.forClass(Entity.class), e -> e.entityTags().contains("moving"))) {
                e.setPos(e.getX(), e.getY(), e.getZ() + dz);
            }
        });
        ClientPreAttackCallback.EVENT.register((mc, p, clicks) -> {
            if (clicks > 0 && !(mc.hitResult instanceof EntityHitResult) && mc.getSingleplayerServer() != null
                    && p.getMainHandItem().getHoverName().getString().equals("Juju Shortbow")) {
                float yaw = p.getYRot(), pitch = p.getXRot();
                mc.getSingleplayerServer().execute(() -> {
                    ServerPlayer sp = SolversGameTest.player(mc.getSingleplayerServer());
                    Arrow a = new Arrow(sp.level(), sp, new ItemStack(Items.ARROW), new ItemStack(Items.BOW)) {
                        private boolean hit;

                        @Override
                        protected void onHitEntity(EntityHitResult result) {
                            if (!hit) { // counted here: a mob just hit takes no damage for half a second
                                hit = true;
                                HITS.incrementAndGet();
                            }
                            super.onHitEntity(result);
                        }
                    };
                    a.shootFromRotation(sp, pitch, yaw, 0, 3, 0);
                    sp.level().addFreshEntity(a);
                    SHOTS.incrementAndGet();
                });
            }
            return false;
        });
    }

    private static void noWeapon(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        hotbar(context, world, 0, new ItemStack(Items.DIAMOND_PICKAXE));
        context.runOnClient(mc -> {
            WeaponChoice.forgetForTest();
            farm.setEnabled(true);
            check(!farm.isEnabled(), "started with nothing but a pickaxe");
        });
    }

    private static void sword(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        ItemStack sword = SolversGameTest.lored(Items.IRON_SWORD, "Test Sword", "Damage: +50", "", "RARE SWORD");
        hotbar(context, world, 2, new ItemStack(Items.DIAMOND_PICKAXE), ItemStack.EMPTY, sword);
        int[][] at = {{6, 0}, {-8, 3}, {2, -10}};
        for (int[] a : at) {
            summon(server, a[0], a[1], "[Lv67] Automaton 15,000/15,000❤", "farmed", 1);
        }
        summon(server, 0, 9, "[Lv10] Sheep 100/100❤", "other", 1);
        int waited = farm(context, world, farm, 3, 600);
        int others = server.computeOnServer(s -> s.overworld().getEntities(
                EntityTypeTest.forClass(Pig.class), e -> e.entityTags().contains("other")).size());
        check(others == 1, "the mob of another name was hit");
        log("sword ok, 3 kills in " + waited + " ticks");

        // Now with the pickaxe in hand: the sword it last fought with is taken.
        hotbar(context, world, 0, new ItemStack(Items.DIAMOND_PICKAXE), ItemStack.EMPTY, sword);
        summon(server, 5, 2, "[Lv67] Automaton 15,000/15,000❤", "farmed", 1);
        farm(context, world, farm, 1, 300);
        check(context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()) == 2, "not with the sword it remembers");
        log("remembered weapon ok");
        clear(server);
    }

    /** One close by that somebody else hunts: hit once, then left alone for the one further away. */
    private static void hunted(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        hotbar(context, world, 0, SolversGameTest.lored(Items.IRON_SWORD, "Test Sword", "Damage: +50", "", "RARE SWORD"));
        HUNTED_HITS.set(0);
        summon(server, 4, 0, "[Lv67] Automaton 15,000/15,000❤", "hunted", 500);
        summon(server, -12, 3, "[Lv67] Automaton 15,000/15,000❤", "farmed", 1);
        farm(context, world, farm, 1, 400);
        check(HUNTED_HITS.get() >= 1 && HUNTED_HITS.get() <= 2, "hits on the hunted mob: " + HUNTED_HITS.get());
        log("hunted mob ok, " + HUNTED_HITS.get() + " hit");
        clear(server);
    }

    /** Nothing left to kill: it walks round without stopping, and goes for one that appears on the way. */
    private static void round(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        context.runOnClient(mc -> farm.setEnabled(true));
        // The round is worked out on another thread in real time, which a sped-up run on a busy computer outpaces.
        long until = System.nanoTime() + 20_000_000_000L;
        while (!context.computeOnClient(mc -> "ROAM".equals(String.valueOf(farm.state()))) && System.nanoTime() < until) {
            context.waitTicks(5);
        }
        check(context.computeOnClient(mc -> "ROAM".equals(String.valueOf(farm.state()))), "not roaming 20 s after the start; "
                + context.computeOnClient(mc -> farm.state() + " " + farm.lastMessage()));
        double walked = 0;
        int still = 0;
        for (int i = 0; i < 40; i++) {
            double[] from = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
            context.waitTicks(5);
            double[] to = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
            double d = Math.hypot(to[0] - from[0], to[1] - from[1]);
            walked += d;
            still = d < 0.2 ? still + 1 : 0;
            check(still < 6, "stood still while roaming; " + context.computeOnClient(mc -> farm.lastMessage()));
        }
        check(walked > 20, "walked only " + walked + " blocks in 10 s of roaming");
        summon(server, 12, 5, "[Lv67] Automaton 15,000/15,000❤", "farmed", 1);
        int waited = 0;
        while (context.computeOnClient(mc -> farm.kills()) < 1 && waited < 400) {
            context.waitTicks(10);
            waited += 10;
        }
        check(context.computeOnClient(mc -> farm.kills()) == 1, "the one that appeared while roaming was not killed");
        context.runOnClient(mc -> farm.setEnabled(false));
        log("round ok, " + Math.round(walked) + " blocks in 10 s");
        clear(server);
    }

    /** A bow that is drawn, against a mob walking to and fro behind a wall. */
    private static void bow(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        hotbar(context, world, 0, SolversGameTest.lored(Items.BOW, "Decent Bow", "Damage: +45", "", "UNCOMMON BOW"),
                new ItemStack(Items.ARROW, 64));
        server.runCommand("execute at @p run fill ~5 ~ ~-4 ~5 ~3 ~4 minecraft:stone");
        summon(server, 10, 0, "[Lv67] Automaton 15,000/15,000❤", "moving", 10);
        moving = true;
        double x = context.computeOnClient(mc -> mc.player.getX());
        int waited = farm(context, world, farm, 1, 900);
        double nearest = context.computeOnClient(mc -> mc.player.getX()) - x;
        check(nearest < 9, "walked up to the mob with a bow, " + nearest + " blocks");
        moving = false;
        log("bow ok, moving mob behind a wall shot in " + waited + " ticks");
        clear(server);
        server.runCommand("execute at @p run fill ~-20 ~ ~-20 ~20 ~4 ~20 minecraft:air");
    }

    private static void shortbow(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        hotbar(context, world, 0, SolversGameTest.lored(Items.BOW, "Juju Shortbow", "Damage: +310", "Shot Cooldown: 0.5s",
                "", "Can damage endermen.", "", "Shortbow: Instantly shoots!", "", "EPIC BOW"));
        SHOTS.set(0);
        HITS.set(0);
        summon(server, 9, 0, "[Lv67] Automaton 15,000/15,000❤", "moving", 40);
        moving = true;
        int waited = farm(context, world, farm, 1, 600);
        moving = false;
        // It turns around every 40 ticks, about every fourth shot: those in the air then, and the last one, may miss.
        check(HITS.get() >= 4 && HITS.get() * 10 >= SHOTS.get() * 6, "shortbow hits: " + HITS.get() + " of " + SHOTS.get());
        log("shortbow ok, moving mob hit with " + HITS.get() + " of " + SHOTS.get() + " arrows in " + waited + " ticks");
        clear(server);

        // Right in front of it, where a left click would be a punch: it steps back and shoots on.
        summon(server, 2, 0, "[Lv67] Automaton 15,000/15,000❤", "farmed", 12);
        double x = context.computeOnClient(mc -> mc.player.getX());
        farm(context, world, farm, 1, 400);
        double back = x - context.computeOnClient(mc -> mc.player.getX());
        log("shortbow up close ok, stepped back " + back);
        clear(server);
    }

    /** Arrows of a plain bow do nothing to Endermen: it says so instead of shooting. */
    private static void enderman(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm) {
        var server = world.getServer();
        hotbar(context, world, 0, SolversGameTest.lored(Items.BOW, "Decent Bow", "Damage: +45", "", "UNCOMMON BOW"),
                new ItemStack(Items.ARROW, 64));
        server.runCommand("execute at @p run summon minecraft:enderman ~7 ~ ~ {NoAI:1b,Tags:[\"farmed\"]}");
        server.runCommand("execute at @p run summon minecraft:armor_stand ~7 ~3 ~"
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"farmed_tag\"],CustomName:\"[Lv42] Automaton\"}");
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(10);
        context.runOnClient(mc -> farm.setEnabled(true));
        context.waitTicks(20);
        String state = context.computeOnClient(mc -> farm.isEnabled() + " " + farm.lastMessage());
        context.runOnClient(mc -> farm.setEnabled(false));
        check(state.startsWith("false") && state.contains("Endermen"), "shot at an Enderman with a plain bow: " + state);
        log("enderman ok");
        clear(server);
    }

    /** Runs the farm until {@code kills}, and fails after {@code limit} ticks; returns how long it took. */
    private static int farm(ClientGameTestContext context, TestSingleplayerContext world, MobFarm farm, int kills, int limit) {
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(10);
        context.runOnClient(mc -> farm.setEnabled(true));
        int waited = 0;
        while (context.computeOnClient(mc -> farm.kills()) < kills && waited < limit) {
            context.waitTicks(5);
            waited += 5;
        }
        int got = context.computeOnClient(mc -> farm.kills());
        String state = context.computeOnClient(mc -> farm.isEnabled() + " " + farm.state() + " " + farm.lastMessage()
                + " at " + mc.player.position() + ", shots " + SHOTS.get());
        context.runOnClient(mc -> farm.setEnabled(false));
        check(got == kills, "killed " + got + " of " + kills + " in " + waited + " ticks; " + state);
        return waited;
    }

    private static void hotbar(ClientGameTestContext context, TestSingleplayerContext world, int held, ItemStack... items) {
        world.getServer().runCommand("clear @p");
        world.getServer().runOnServer(s -> {
            var inv = SolversGameTest.player(s).getInventory();
            for (int i = 0; i < items.length; i++) {
                inv.setItem(i, items[i].copy());
            }
        });
        world.getConnection().waitForClientboundPackets();
        context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(held));
        context.waitTicks(5);
    }

    private static void clear(TestServerContext server) {
        server.runCommand("kill @e[type=!minecraft:player]");
    }

    private static void summon(TestServerContext server, int dx, int dz, String name, String group, int health) {
        server.runCommand("execute at @p run summon minecraft:pig ~" + dx + " ~ ~" + dz + " {NoAI:1b,Health:" + health
                + "f,attributes:[{id:\"minecraft:max_health\",base:" + health + "}],Tags:[\"" + group + "\"]}");
        server.runCommand("execute at @p run summon minecraft:armor_stand ~" + dx + " ~1.5 ~" + dz
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"" + (group.equals("moving") ? group : group + "_tag")
                + "\"],CustomName:\"" + name + "\"}");
    }

    private static void log(String s) {
        System.out.println("[gametest] mob farm " + s);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
