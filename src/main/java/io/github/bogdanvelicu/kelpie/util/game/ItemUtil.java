package io.github.bogdanvelicu.kelpie.util.game;

import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Item inspection for overlays, trash filters and Bazaar/price features. Reads
 * the data-component item model used in this Minecraft era (lore and custom name
 * are {@code DataComponents}, not raw NBT). Names and lore are §-stripped.
 *
 * <p>Skyblock stores its item id and attributes in the {@code CUSTOM_DATA}
 * component under an {@code ExtraAttributes} compound; {@link #skyblockId(ItemStack)}
 * reads {@code ExtraAttributes.id} from there.
 */
public final class ItemUtil {
    private ItemUtil() {
    }

    /** Display (hover) name, §-stripped; {@code ""} for empty stacks. */
    public static String name(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return HypixelUtil.strip(stack.getHoverName().getString());
    }

    /** Lore lines, §-stripped; empty list for empty stacks or no lore. */
    public static List<String> lore(ItemStack stack) {
        List<String> out = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return out;
        }
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        for (Component line : lore.lines()) {
            out.add(HypixelUtil.strip(line.getString()));
        }
        return out;
    }

    /**
     * The Skyblock item id (e.g. {@code "HYPERION"}, {@code "ASPECT_OF_THE_END"}),
     * or {@code ""} when the stack has no {@code ExtraAttributes.id}.
     */
    public static String skyblockId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return "";
        }
        CompoundTag tag = data.copyTag();
        // CompoundTag accessors return Optional in this MC era.
        // Newer Skyblock items carry the id at the top level of custom_data; older ones under ExtraAttributes.
        return tag.getCompound("ExtraAttributes")
                .flatMap(ea -> ea.getString("id"))
                .or(() -> tag.getString("id"))
                .orElse("");
    }

    /**
     * The base64 {@code textures} property value of a player-head stack's profile (the skull
     * texture Skyblock uses to tell heads apart), or {@code ""} when it has none.
     */
    public static String skullTexture(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        ResolvableProfile profile = stack.get(DataComponents.PROFILE);
        return profile == null ? "" : profileTexture(profile.partialProfile());
    }

    /** The base64 {@code textures} property value of a game profile, or {@code ""}. */
    public static String profileTexture(GameProfile profile) {
        if (profile == null) {
            return "";
        }
        for (Property p : profile.properties().get("textures")) {
            return p.value();
        }
        return "";
    }

    /**
     * The skin hash (last path segment of the texture URL) inside a base64 {@code textures} value,
     * e.g. {@code 77f7a7bc…}; {@code ""} when it cannot be decoded. Lets matchers compare by hash,
     * which survives Hypixel re-signing the same skin with a new timestamp.
     */
    public static String textureHash(String base64) {
        if (base64 == null || base64.isEmpty()) {
            return "";
        }
        try {
            String json = new String(java.util.Base64.getDecoder().decode(base64.trim()),
                    java.nio.charset.StandardCharsets.UTF_8);
            int i = json.indexOf("/texture/");
            if (i < 0) {
                return "";
            }
            int start = i + "/texture/".length();
            int end = start;
            while (end < json.length() && Character.isLetterOrDigit(json.charAt(end))) {
                end++;
            }
            return json.substring(start, end);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /** Whether the stack has SkyBlock enchantments (kept next to its id, not as vanilla ones). */
    public static boolean hasSkyblockEnchantments(ItemStack stack) {
        CustomData data = stack == null || stack.isEmpty() ? null : stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return false;
        }
        CompoundTag tag = data.copyTag();
        return tag.getCompound("ExtraAttributes").flatMap(ea -> ea.getCompound("enchantments"))
                .or(() -> tag.getCompound("enchantments")).map(e -> !e.isEmpty()).orElse(false);
    }

    /** True when the stack carries a Skyblock {@code ExtraAttributes.id}. */
    public static boolean isSkyblockItem(ItemStack stack) {
        return !skyblockId(stack).isEmpty();
    }

    /**
     * The vanilla item registry path (e.g. {@code "red_stained_glass_pane"},
     * {@code "diamond_sword"}), or {@code ""} for empty stacks. Useful for GUI
     * solvers that key off the pane/item type shown in a container slot.
     */
    public static String vanillaId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    private static final java.util.regex.Pattern TEXTURE_URL =
            java.util.regex.Pattern.compile("texture/([0-9a-fA-F]+)");

    /**
     * The skin-texture hash of a player-head stack (the last path segment of the {@code textures} profile
     * property's skin URL, e.g. {@code 5662b6fb…e461}), or {@code ""} for anything else. Hypixel's custom
     * mob heads (blood mobs, the Watcher) are told apart by this.
     */
    public static String skullTextureHash(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        net.minecraft.world.item.component.ResolvableProfile profile = stack.get(DataComponents.PROFILE);
        if (profile == null) {
            return "";
        }
        try {
            for (com.mojang.authlib.properties.Property p : profile.partialProfile().properties().get("textures")) {
                String json = new String(java.util.Base64.getDecoder().decode(p.value().trim()),
                        java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = TEXTURE_URL.matcher(json);
                if (m.find()) {
                    return m.group(1).toLowerCase(java.util.Locale.ROOT);
                }
            }
        } catch (RuntimeException ignored) {
            // malformed property: not one of ours
        }
        return "";
    }

    /** The item in the player's main hand (may be {@link ItemStack#EMPTY}, never null). */
    public static ItemStack heldItem() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
    }

    /** The player's full inventory contents (empty list when no player). */
    public static List<ItemStack> inventory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return List.of();
        }
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
            out.add(s);
        }
        return out;
    }
}
