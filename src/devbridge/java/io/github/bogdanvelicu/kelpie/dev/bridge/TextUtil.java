package io.github.bogdanvelicu.kelpie.dev.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

/** JSON shapes shared by the bridge readers: legacy (§-coded) text, vectors, items. */
final class TextUtil {
    private TextUtil() {
    }

    /**
     * The component as legacy §-coded text: colours and decorations become §-codes, so a module
     * author sees the same formatting a regex over the raw string would. Literal § codes Hypixel
     * already put in the text pass through unchanged.
     */
    static String legacy(Component c) {
        if (c == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        net.minecraft.network.chat.FormattedText.StyledContentConsumer<Object> visitor = (style, text) -> {
            if (!text.isEmpty()) {
                String codes = codes(style);
                // A plain segment needs a reset only when something styled came before it.
                sb.append(sb.isEmpty() && codes.equals("§r") ? "" : codes).append(text);
            }
            return Optional.empty();
        };
        //? if >=26.4 {
        c.visitUnbounded(visitor, Style.EMPTY);
        //?} else {
        /*c.visit(visitor, Style.EMPTY);
        *///?}
        return sb.toString();
    }

    private static String codes(Style style) {
        StringBuilder sb = new StringBuilder();
        TextColor color = style.getColor();
        if (color != null) {
            String name = color.serialize();
            ChatFormatting f = null;
            for (ChatFormatting cf : ChatFormatting.values()) {
                if (cf.name().equalsIgnoreCase(name)) {
                    f = cf;
                }
            }
            // ChatFormatting#toString is its "§x" code; hex colours have no legacy code, so keep them as §#rrggbb.
            sb.append(f != null ? f.toString() : "§#" + name.replace("#", ""));
        } else {
            sb.append("§r");
        }
        if (style.isBold()) {
            sb.append("§l");
        }
        if (style.isItalic()) {
            sb.append("§o");
        }
        if (style.isUnderlined()) {
            sb.append("§n");
        }
        if (style.isStrikethrough()) {
            sb.append("§m");
        }
        if (style.isObfuscated()) {
            sb.append("§k");
        }
        return sb.toString();
    }

    static JsonArray vec(double x, double y, double z) {
        JsonArray a = new JsonArray();
        a.add(round(x));
        a.add(round(y));
        a.add(round(z));
        return a;
    }

    static JsonArray vec(Vec3 v) {
        return vec(v.x, v.y, v.z);
    }

    static JsonArray pos(BlockPos p) {
        JsonArray a = new JsonArray();
        a.add(p.getX());
        a.add(p.getY());
        a.add(p.getZ());
        return a;
    }

    static double round(double d) {
        return Math.round(d * 1000.0) / 1000.0;
    }

    static JsonArray strings(List<String> lines) {
        JsonArray a = new JsonArray();
        lines.forEach(a::add);
        return a;
    }

    /** An item stack: vanilla id, count, plain + legacy name, Skyblock id, lore. Null for empty. */
    static JsonObject item(ItemStack stack, boolean withLore) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", ItemUtil.vanillaId(stack));
        o.addProperty("count", stack.getCount());
        o.addProperty("name", ItemUtil.name(stack));
        o.addProperty("nameLegacy", legacy(stack.getHoverName()));
        String sb = ItemUtil.skyblockId(stack);
        if (!sb.isEmpty()) {
            o.addProperty("skyblockId", sb);
        }
        if (withLore) {
            List<String> lore = ItemUtil.lore(stack);
            if (!lore.isEmpty()) {
                o.add("lore", strings(lore));
            }
        }
        return o;
    }
}
