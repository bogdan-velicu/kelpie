package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.input.UseItemEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Which weapon a macro fights with: the one held when it starts, else the one last fought with (by the player or a
 * macro, remembered by item id across restarts) if it is on the hotbar. Weapons are never compared: whether a sword, a
 * bow or a staff is the better one depends on the player's build, which an item's stats do not show.
 *
 * <p>One per macro: {@link #pick} when it starts, {@link #hold} before it fights.
 */
public final class WeaponChoice {
    /** For the chat, when there is nothing to fight with. */
    public static final String NONE = "§cNo weapon: hold the one you fight with, then start it again.";

    private static final Path FILE = Kelpie.DIR.resolve("config").resolve("weapon.txt");
    /** Id of the weapon last fought with; null before the file was read, "" for none. */
    private static String last;

    private final Consumer<String> say;
    private Weapon weapon;
    private String announced;

    /** {@code say} gets the line that names the weapon picked, once a run. */
    public WeaponChoice(Consumer<String> say) {
        this.say = say;
    }

    /** Watches what the player fights with. Once, at startup. */
    public static void init() {
        ClientPreAttackCallback.EVENT.register((mc, p, clicks) -> {
            if (clicks > 0) {
                fought(p, false);
            }
            return false;
        });
        UseItemEvents.register(() -> {
            LocalPlayer p = Minecraft.getInstance().player;
            if (p != null) {
                fought(p, true);
            }
            return false;
        });
    }

    /** The player clicked with what they hold; a right click only counts with a bow (it shoots). */
    private static void fought(LocalPlayer p, boolean rightClick) {
        ItemStack held = p.getMainHandItem();
        if (held.isEmpty() || Weapon.idOf(held).equals(last())) {
            return;
        }
        Weapon w = Weapon.of(p.getInventory().getSelectedSlot(), held);
        if (w != null && (!rightClick || w.style() == Weapon.Style.BOW)) {
            remember(w.id());
        }
    }

    /** Starts over with what is held now, else the weapon last fought with; null when neither is on the hotbar. */
    public Weapon pick() {
        weapon = null;
        announced = null;
        BowAttack.trustQuiver();
        return get();
    }

    /** The weapon picked, where it is now; picks again when it left the hotbar. Null when there is none. */
    public Weapon get() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return null;
        }
        List<ItemStack> hotbar = p.getInventory().getNonEquipmentItems().subList(0, 9);
        if (weapon != null && !Weapon.idOf(hotbar.get(weapon.slot())).equals(weapon.id())) {
            int slot = slotOf(weapon.id(), weapon.slot(), hotbar.stream().map(Weapon::idOf).toList());
            weapon = slot < 0 ? null : weapon.inSlot(slot);
        }
        if (weapon == null) {
            weapon = choose(p.getInventory().getSelectedSlot(), last(), read(hotbar));
        }
        return weapon;
    }

    /** Takes the weapon in hand and says once which it is; null, with nothing said, when there is none. */
    public Weapon hold() {
        Weapon w = get();
        if (w == null) {
            return null;
        }
        w.hold();
        remember(w.id());
        if (!w.id().equals(announced)) {
            announced = w.id();
            say.accept("Fighting with " + w.name() + switch (w.style()) {
                case MELEE -> ".";
                case BOW -> w.shortbow() ? ", a shortbow." : ", a bow.";
                case MAGE -> ". Casting " + w.ability().name() + " is not supported yet, so it only hits with it.";
            });
        }
        return w;
    }

    /** The slot with item {@code id}, {@code before} first; -1 when it is not there. */
    static int slotOf(String id, int before, List<String> hotbar) {
        return hotbar.get(before).equals(id) ? before : hotbar.indexOf(id);
    }

    /** The weapon in slot {@code held}, else the one with id {@code last}, else null. */
    static Weapon choose(int held, String last, List<Weapon> hotbar) {
        Weapon remembered = null;
        for (Weapon w : hotbar) {
            if (w.slot() == held) {
                return w;
            }
            if (remembered == null && w.id().equals(last)) {
                remembered = w;
            }
        }
        return remembered;
    }

    private static List<Weapon> read(List<ItemStack> hotbar) {
        List<Weapon> out = new java.util.ArrayList<>();
        for (int i = 0; i < hotbar.size(); i++) {
            Weapon w = Weapon.of(i, hotbar.get(i));
            if (w != null) {
                out.add(w);
            }
        }
        return out;
    }

    private static String last() {
        if (last == null) {
            try {
                last = Files.exists(FILE) ? Files.readString(FILE).strip() : "";
            } catch (IOException e) {
                Kelpie.LOGGER.warn("Could not read {}", FILE, e);
                last = "";
            }
        }
        return last;
    }

    private static void remember(String id) {
        if (id.equals(last())) {
            return;
        }
        last = id;
        DebugLog.log("weapon", "last fought with " + id);
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, id);
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Could not write {}", FILE, e);
        }
    }

    /** Forgets the weapon last fought with (gametests). */
    public static void forgetForTest() {
        remember("");
    }
}
