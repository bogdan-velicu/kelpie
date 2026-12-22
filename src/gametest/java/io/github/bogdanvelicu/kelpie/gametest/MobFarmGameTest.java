package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.combat.MobFarm;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Mob Farm in a real world: three mobs with a SkyBlock nametag around the player, one of another name. It walks to
 * and kills the three, leaves the other alone, then goes round the places without stopping and finds one that appears.
 */
public class MobFarmGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("combat")) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var server = world.getServer();
            int[][] at = {{6, 0}, {-8, 3}, {2, -10}};
            for (int[] a : at) {
                summon(server, a[0], a[1], "[Lv67] Automaton 15,000/15,000❤", "farmed");
            }
            summon(server, 0, 9, "[Lv10] Sheep 100/100❤", "other");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10);
            MobFarm farm = context.computeOnClient(mc -> ModuleManager.get(MobFarm.class));
            context.runOnClient(mc -> farm.setEnabled(true));
            int waited = 0;
            while (context.computeOnClient(mc -> farm.kills()) < 3 && waited < 600) {
                context.waitTicks(10);
                waited += 10;
            }
            int kills = context.computeOnClient(mc -> farm.kills());
            String state = context.computeOnClient(mc -> farm.isEnabled() + " " + farm.state() + " " + farm.lastMessage());
            check(kills == 3, "killed " + kills + " of 3 in " + waited + " ticks; " + state);
            // The round is worked out on another thread in real time, which a sped-up run on a busy computer outpaces.
            long until = System.nanoTime() + 20_000_000_000L;
            while (context.computeOnClient(mc -> "WAIT".equals(String.valueOf(farm.state()))) && System.nanoTime() < until) {
                context.waitTicks(5);
            }
            check(context.computeOnClient(mc -> "ROAM".equals(String.valueOf(farm.state()))), "not roaming 20 s after the last kill; "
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
            summon(server, 12, 5, "[Lv67] Automaton 15,000/15,000❤", "farmed");
            waited = 0;
            while (context.computeOnClient(mc -> farm.kills()) < 4 && waited < 400) {
                context.waitTicks(10);
                waited += 10;
            }
            check(context.computeOnClient(mc -> farm.kills()) == 4, "the one that appeared while roaming was not killed");
            context.runOnClient(mc -> farm.setEnabled(false));
            int others = server.computeOnServer(s -> s.overworld().getEntities(
                    net.minecraft.world.level.entity.EntityTypeTest.forClass(net.minecraft.world.entity.animal.pig.Pig.class),
                    e -> e.entityTags().contains("other")).size());
            check(others == 1, "the mob of another name was hit");
            System.out.println("[gametest] mob farm ok, 4 kills, " + Math.round(walked) + " blocks roamed in 10 s");
        }
    }

    private static void summon(Object server, int dx, int dz, String name, String group) {
        var s = (net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext) server;
        s.runCommand("execute at @p run summon minecraft:pig ~" + dx + " ~ ~" + dz
                + " {NoAI:1b,Health:1f,Tags:[\"" + group + "\"]}");
        s.runCommand("execute at @p run summon minecraft:armor_stand ~" + dx + " ~1.5 ~" + dz
                + " {Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,Tags:[\"" + group + "_tag\"],CustomName:\""
                + name + "\"}");
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
