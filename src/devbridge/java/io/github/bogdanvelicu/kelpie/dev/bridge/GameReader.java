package io.github.bogdanvelicu.kelpie.dev.bridge;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.WorldUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds the bridge's read-only JSON views of the game. Every method must run on the client thread. */
final class GameReader {
    static final int MAX_ENTITIES = 96;
    static final int MAX_BLOCK_RADIUS = 8;

    private GameReader() {
    }

    /** Options for {@link #snapshot}. */
    record SnapshotOptions(double radius, int chatLines, boolean lore, boolean inventory) {
    }

    static JsonObject snapshot(SnapshotOptions opt) {
        Minecraft mc = Minecraft.getInstance();
        JsonObject o = new JsonObject();
        o.addProperty("time", Clock.now());
        o.addProperty("inWorld", mc.level != null && mc.player != null);
        var screen = mc.gui.screen();
        o.addProperty("screen", screen == null ? null : screen.getClass().getSimpleName());
        o.add("location", location());
        if (mc.player != null && mc.level != null) {
            o.add("player", player(mc.player, opt.inventory()));
            o.add("entities", entities(mc.player, opt.radius()));
            o.add("lookTarget", look());
        }
        o.add("sidebar", TextUtil.strings(HypixelUtil.sidebarLines()));
        o.add("tabList", TextUtil.strings(PlayerListUtil.tabLines()));
        o.add("container", container(opt.lore()));
        o.add("chat", EventLog.last(opt.chatLines(), Set.of("chat")));
        JsonArray bar = EventLog.last(1, Set.of("actionbar"));
        o.add("actionbar", bar.isEmpty() ? null : bar.get(0));
        o.add("modules", modules(true, false));
        o.addProperty("eventSeq", EventLog.latestSeq());
        return o;
    }

    static JsonObject location() {
        Minecraft mc = Minecraft.getInstance();
        JsonObject o = new JsonObject();
        o.addProperty("onHypixel", HypixelUtil.onHypixel());
        o.addProperty("area", HypixelUtil.area());
        o.addProperty("subArea", HypixelUtil.subArea());
        o.addProperty("dimension", mc.level == null ? null : String.valueOf(mc.level.dimension().identifier()));
        o.addProperty("server", mc.getCurrentServer() == null ? (mc.hasSingleplayerServer() ? "singleplayer" : null)
                : mc.getCurrentServer().ip);
        return o;
    }

    private static JsonObject player(LocalPlayer p, boolean inventory) {
        JsonObject o = new JsonObject();
        o.addProperty("name", p.getName().getString());
        o.add("pos", TextUtil.vec(p.position()));
        o.add("blockPos", TextUtil.pos(p.blockPosition()));
        o.addProperty("yaw", TextUtil.round(p.getYRot()));
        o.addProperty("pitch", TextUtil.round(p.getXRot()));
        o.addProperty("health", p.getHealth());
        o.addProperty("maxHealth", p.getMaxHealth());
        o.addProperty("food", p.getFoodData().getFoodLevel());
        o.addProperty("onGround", p.onGround());
        o.addProperty("selectedSlot", p.getInventory().getSelectedSlot());
        o.add("heldItem", TextUtil.item(p.getMainHandItem(), true));
        JsonArray hotbar = new JsonArray();
        for (int i = 0; i < 9; i++) {
            hotbar.add(TextUtil.item(p.getInventory().getItem(i), false));
        }
        o.add("hotbar", hotbar);
        o.add("equipment", equipment(p));
        if (inventory) {
            JsonArray inv = new JsonArray();
            for (int i = 9; i < 36; i++) {
                inv.add(TextUtil.item(p.getInventory().getItem(i), true));
            }
            o.add("inventory", inv);
        }
        return o;
    }

    private static JsonObject equipment(LivingEntity e) {
        JsonObject o = new JsonObject();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot == EquipmentSlot.MAINHAND && e instanceof LocalPlayer) {
                continue;
            }
            JsonObject item = TextUtil.item(e.getItemBySlot(slot), false);
            if (item != null) {
                o.add(slot.getName(), item);
            }
        }
        return o;
    }

    private static JsonArray entities(LocalPlayer self, double radius) {
        Minecraft mc = Minecraft.getInstance();
        AABB box = self.getBoundingBox().inflate(radius);
        List<Entity> found = new ArrayList<>(mc.level.getEntities(self, box, e -> e.distanceTo(self) <= radius));
        found.sort(Comparator.comparingDouble(e -> e.distanceToSqr(self)));
        List<ArmorStand> stands = new ArrayList<>();
        for (Entity e : found) {
            if (e instanceof ArmorStand a && a.hasCustomName()) {
                stands.add(a);
            }
        }
        JsonArray out = new JsonArray();
        for (Entity e : found) {
            if (out.size() >= MAX_ENTITIES) {
                break;
            }
            out.add(entity(e, self, stands));
        }
        return out;
    }

    static JsonObject entity(Entity e, Entity self, List<ArmorStand> stands) {
        JsonObject o = new JsonObject();
        o.addProperty("id", e.getId());
        o.addProperty("uuid", e.getUUID().toString());
        o.addProperty("type", String.valueOf(EntityType.getKey(e.getType())));
        o.add("pos", TextUtil.vec(e.position()));
        if (self != null) {
            o.addProperty("distance", TextUtil.round(e.distanceTo(self)));
        }
        o.addProperty("name", HypixelUtil.strip(e.getName().getString()));
        if (e.hasCustomName() && e.getCustomName() != null) {
            o.addProperty("customName", HypixelUtil.strip(e.getCustomName().getString()));
            o.addProperty("customNameLegacy", TextUtil.legacy(e.getCustomName()));
        }
        if (e.isInvisible()) {
            o.addProperty("invisible", true);
        }
        if (e instanceof LivingEntity le) {
            o.addProperty("health", le.getHealth());
            o.addProperty("maxHealth", le.getMaxHealth());
            JsonObject eq = equipment(le);
            if (!eq.isEmpty()) {
                o.add("equipment", eq);
            }
        }
        if (!(e instanceof ArmorStand) && stands != null) {
            // Skyblock nametags: armor stands stacked above the body (topmost first).
            List<ArmorStand> above = new ArrayList<>();
            for (ArmorStand a : stands) {
                double dx = a.getX() - e.getX();
                double dz = a.getZ() - e.getZ();
                double dy = a.getY() - e.getY();
                if (dx * dx + dz * dz <= 0.36 && dy >= 0 && dy <= e.getBbHeight() + 2.5) {
                    above.add(a);
                }
            }
            above.sort(Comparator.comparingDouble((ArmorStand a) -> -a.getY()));
            if (!above.isEmpty()) {
                JsonArray labels = new JsonArray();
                for (ArmorStand a : above) {
                    labels.add(HypixelUtil.strip(a.getCustomName().getString()));
                }
                o.add("labels", labels);
            }
        }
        return o;
    }

    static JsonObject container(boolean lore) {
        if (!ContainerUtil.isOpen()) {
            return null;
        }
        JsonObject o = new JsonObject();
        o.addProperty("title", ContainerUtil.title());
        o.addProperty("containerId", ContainerUtil.containerId());
        o.addProperty("size", ContainerUtil.containerSize());
        JsonArray slots = new JsonArray();
        for (ContainerUtil.SlotView s : ContainerUtil.gridSlots()) {
            if (s.isEmpty()) {
                continue;
            }
            JsonObject item = TextUtil.item(s.stack(), lore);
            item.addProperty("slot", s.index());
            slots.add(item);
        }
        o.add("slots", slots);
        return o;
    }

    static JsonObject look() {
        Minecraft mc = Minecraft.getInstance();
        HitResult hit = mc.hitResult;
        JsonObject o = new JsonObject();
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            o.addProperty("type", "miss");
            return o;
        }
        if (hit instanceof BlockHitResult b) {
            o.addProperty("type", "block");
            o.add("pos", TextUtil.pos(b.getBlockPos()));
            o.addProperty("face", b.getDirection().getName());
            BlockState st = WorldUtil.blockAt(b.getBlockPos());
            o.addProperty("block", WorldUtil.blockId(b.getBlockPos()));
            o.addProperty("state", st == null ? null : st.toString());
        } else if (hit instanceof EntityHitResult eh) {
            o.addProperty("type", "entity");
            o.add("entity", entity(eh.getEntity(), mc.player, null));
        }
        o.add("hit", TextUtil.vec(hit.getLocation()));
        return o;
    }

    /** Which chunks within the render distance the client holds (incl. cache mods' fake chunks), and their bounds. */
    static JsonObject chunks() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            throw new IllegalArgumentException("not in a world");
        }
        int rd = mc.options.getEffectiveRenderDistance();
        int pcx = mc.player.blockPosition().getX() >> 4;
        int pcz = mc.player.blockPosition().getZ() >> 4;
        int count = 0;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int cx = pcx - rd; cx <= pcx + rd; cx++) {
            for (int cz = pcz - rd; cz <= pcz + rd; cz++) {
                if (mc.level.getChunkSource().getChunkNow(cx, cz) != null) {
                    count++;
                    minX = Math.min(minX, cx);
                    maxX = Math.max(maxX, cx);
                    minZ = Math.min(minZ, cz);
                    maxZ = Math.max(maxZ, cz);
                }
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("renderDistance", rd);
        o.addProperty("loaded", count);
        if (count > 0) {
            o.addProperty("minBlockX", minX * 16);
            o.addProperty("maxBlockX", maxX * 16 + 15);
            o.addProperty("minBlockZ", minZ * 16);
            o.addProperty("maxBlockZ", maxZ * 16 + 15);
        }
        return o;
    }

    /**
     * Plan (search only, nothing moves) from the player to {@code (x, y, z)}; waits off the client thread.
     * Reports status, timing, explored nodes, length, jumps and a thinned list of the path's nodes.
     */
    static JsonObject path(int x, int y, int z, int radius, int maxRange, long timeoutMs, double weight, int maxNodes)
            throws Exception {
        var settings = new io.github.bogdanvelicu.kelpie.util.path.PathSettings().maxRange(maxRange).timeoutMs(timeoutMs)
                .maxNodes(maxNodes);
        settings.heuristicWeight = weight;
        BlockPos target = new BlockPos(x, y, z);
        var future = DevBridge.onClient(() -> {
            var self = Minecraft.getInstance().player;
            var boost = self == null ? null : self.getEffect(net.minecraft.world.effect.MobEffects.JUMP_BOOST);
            settings.applyJumpBoost(boost == null ? -1 : boost.getAmplifier());
            return io.github.bogdanvelicu.kelpie.util.path.Pathfinder.findAsync(io.github.bogdanvelicu.kelpie.util.path.Pathfinder.playerStart(),
                    radius > 0 ? io.github.bogdanvelicu.kelpie.util.path.Goal.near(target, radius)
                            : io.github.bogdanvelicu.kelpie.util.path.Goal.block(target), settings);
        });
        var r = future.get(timeoutMs + 5000, java.util.concurrent.TimeUnit.MILLISECONDS);
        JsonObject o = new JsonObject();
        o.addProperty("status", r.status().name());
        o.addProperty("reason", r.reason());
        o.addProperty("millis", r.millis());
        o.addProperty("explored", r.explored());
        o.addProperty("nodes", r.nodes().size());
        o.addProperty("maxJump", settings.maxJump);
        o.addProperty("maxFall", settings.maxFall);
        double len = 0;
        int jumps = 0;
        JsonArray pts = new JsonArray();
        for (int i = 0; i < r.nodes().size(); i++) {
            var n = r.nodes().get(i);
            if (i > 0) {
                var a = r.nodes().get(i - 1);
                len += Math.sqrt(Math.pow(n.x() - a.x(), 2) + Math.pow(n.y() - a.y(), 2) + Math.pow(n.z() - a.z(), 2));
            }
            if (n.move().needsJump()) {
                jumps++;
            }
            if (i % 8 == 0 || i == r.nodes().size() - 1) {
                pts.add(n.x() + "," + n.y() + "," + n.z() + " " + n.move());
            }
        }
        o.addProperty("length", Math.round(len * 10) / 10.0);
        o.addProperty("jumps", jumps);
        o.add("path", pts);
        if (r.usable()) {
            o.add("teleport", DevBridge.onClient(() -> teleportPreview(r.nodes())));
        }
        return o;
    }

    /** The teleport item on the hotbar, the mana reading, and the hops a walk along {@code nodes} would take. */
    private static JsonObject teleportPreview(java.util.List<io.github.bogdanvelicu.kelpie.util.path.PathNode> nodes) {
        JsonObject o = new JsonObject();
        var item = io.github.bogdanvelicu.kelpie.util.path.TeleportItem.find();
        o.addProperty("mana", io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker.mana());
        o.addProperty("maxMana", io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker.max());
        if (item == null || Minecraft.getInstance().level == null) {
            o.addProperty("item", "none");
            return o;
        }
        o.addProperty("item", String.format(java.util.Locale.ROOT, "slot %d, instant %d (%d mana), etherwarp %d (%d mana)",
                item.slot(), item.instantRange(), item.instantMana(), item.etherRange(), item.etherMana()));
        var hops = io.github.bogdanvelicu.kelpie.util.path.TeleportPlanner.plan(
                io.github.bogdanvelicu.kelpie.util.path.TeleportPlanner.Blocks.of(Minecraft.getInstance().level), nodes, item,
                new io.github.bogdanvelicu.kelpie.util.path.PathSettings().teleportMinSaving);
        JsonArray arr = new JsonArray();
        double saved = 0;
        int mana = 0;
        for (var h : hops) {
            saved += h.saving();
            mana += h.kind() == io.github.bogdanvelicu.kelpie.util.path.TeleportPlanner.Kind.ETHERWARP ? item.etherMana() : item.instantMana();
            arr.add(String.format(java.util.Locale.ROOT, "%s -> node %d (%d,%d,%d) saves %.0f", h.kind(), h.index(),
                    h.land().getX(), h.land().getY(), h.land().getZ(), h.saving()));
        }
        o.add("hops", arr);
        o.addProperty("blocksSaved", Math.round(saved));
        o.addProperty("manaNeeded", mana);
        return o;
    }

    /** Non-air blocks in a cube of {@code radius} (capped) around the player, plus a count per block id. */
    static JsonObject blocks(int radius, boolean includeAir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            throw new IllegalArgumentException("not in a world");
        }
        int r = Math.max(0, Math.min(MAX_BLOCK_RADIUS, radius));
        BlockPos c = mc.player.blockPosition();
        JsonArray list = new JsonArray();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = c.offset(dx, dy, dz);
                    BlockState st = mc.level.getBlockState(p);
                    if (st.isAir() && !includeAir) {
                        continue;
                    }
                    String id = String.valueOf(BuiltInRegistries.BLOCK.getKey(st.getBlock()));
                    counts.merge(id, 1, Integer::sum);
                    JsonObject b = new JsonObject();
                    b.add("pos", TextUtil.pos(p));
                    b.addProperty("id", id);
                    String s = st.toString();
                    int bracket = s.indexOf('[');
                    if (bracket >= 0) {
                        b.addProperty("props", s.substring(bracket));
                    }
                    list.add(b);
                }
            }
        }
        JsonObject o = new JsonObject();
        o.add("center", TextUtil.pos(c));
        o.addProperty("radius", r);
        JsonObject cnt = new JsonObject();
        counts.forEach(cnt::addProperty);
        o.add("counts", cnt);
        o.add("blocks", list);
        return o;
    }

    /** Modules (only enabled ones when {@code enabledOnly}), optionally with their settings. */
    static JsonArray modules(boolean enabledOnly, boolean settings) {
        JsonArray out = new JsonArray();
        for (Module m : ModuleManager.getModules()) {
            if (enabledOnly && !m.isEnabled()) {
                continue;
            }
            out.add(module(m, settings));
        }
        return out;
    }

    static JsonObject module(Module m, boolean settings) {
        JsonObject o = new JsonObject();
        o.addProperty("name", m.getName());
        o.addProperty("category", m.getCategory().name());
        o.addProperty("enabled", m.isEnabled());
        if (m instanceof MacroModule<?> macro) {
            o.addProperty("state", String.valueOf(macro.state()));
            o.addProperty("lastMessage", macro.lastMessage());
        }
        if (settings) {
            o.addProperty("description", m.getDescription());
            JsonArray arr = new JsonArray();
            for (Setting<?> s : m.getSettings()) {
                arr.add(setting(s));
            }
            o.add("settings", arr);
        }
        return o;
    }

    static JsonObject setting(Setting<?> s) {
        JsonObject o = new JsonObject();
        o.addProperty("name", s.getName());
        o.addProperty("value", s.serialize());
        switch (s) {
            case BooleanSetting _ -> o.addProperty("type", "boolean");
            case NumberSetting n -> {
                o.addProperty("type", "number");
                o.addProperty("min", n.getMin());
                o.addProperty("max", n.getMax());
                o.addProperty("step", n.getStep());
            }
            case ModeSetting m -> {
                o.addProperty("type", "mode");
                o.addProperty("value", m.getSelected());
                o.add("options", TextUtil.strings(List.of(m.getOptions())));
            }
            case StringListSetting _ -> o.addProperty("type", "list");
            case StringSetting _ -> o.addProperty("type", "text");
            default -> o.addProperty("type", s.getClass().getSimpleName());
        }
        return o;
    }
}
