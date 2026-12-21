package io.github.bogdanvelicu.kelpie.dev.bridge;

import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The bridge's few write actions (dev only, all client-side): toggle a module, change a setting,
 * show/inject a local chat line, take a screenshot. Nothing here sends packets to the server.
 */
final class DevActions {
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private DevActions() {
    }

    static Module findModule(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("module name required");
        }
        String want = name.trim();
        for (Module m : ModuleManager.getModules()) {
            if (m.getName().equalsIgnoreCase(want) || Module.slug(m.getName()).equalsIgnoreCase(want)) {
                return m;
            }
        }
        throw new IllegalArgumentException("no module named '" + name + "'");
    }

    static JsonObject toggle(String name, Boolean enabled) {
        return DevBridge.onClient(() -> {
            Module m = findModule(name);
            m.setEnabled(enabled == null ? !m.isEnabled() : enabled);
            return GameReader.module(m, false);
        });
    }

    static JsonObject setSetting(String moduleName, String settingName, String value) {
        if (value == null) {
            throw new IllegalArgumentException("value required");
        }
        return DevBridge.onClient(() -> {
            Module m = findModule(moduleName);
            Setting<?> s = m.getSettings().stream()
                    .filter(x -> x.getName().equalsIgnoreCase(settingName == null ? "" : settingName.trim()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "module '" + m.getName() + "' has no setting '" + settingName + "'"));
            String v = value.trim();
            switch (s) {
                case BooleanSetting b -> {
                    if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) {
                        throw new IllegalArgumentException("boolean setting needs true/false");
                    }
                    b.set(Boolean.parseBoolean(v));
                }
                case NumberSetting n -> {
                    try {
                        n.set(Double.parseDouble(v));
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("number setting needs a number, got '" + v + "'");
                    }
                }
                case ModeSetting mode -> {
                    String[] opts = mode.getOptions();
                    int idx = -1;
                    for (int i = 0; i < opts.length; i++) {
                        if (opts[i].equalsIgnoreCase(v)) {
                            idx = i;
                        }
                    }
                    if (idx < 0) {
                        throw new IllegalArgumentException("mode must be one of " + String.join(", ", opts));
                    }
                    mode.set(idx);
                }
                case StringListSetting list -> list.deserialize(v);
                case StringSetting text -> text.set(v);
                default -> throw new IllegalArgumentException("unsupported setting type " + s.getClass().getSimpleName());
            }
            JsonObject o = GameReader.setting(s);
            o.addProperty("module", m.getName());
            return o;
        });
    }

    /**
     * Client-side chat line. {@code inject=false}: shown in chat only (bridge-prefixed). {@code
     * inject=true}: handled exactly like an incoming server system message (or action bar when
     * {@code overlay}), so every chat listener and module reacts to it. Never sent to the server.
     */
    static JsonObject chatLocal(String text, boolean inject, boolean overlay) {
        if (text == null) {
            throw new IllegalArgumentException("text required");
        }
        return DevBridge.onClient(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (inject) {
                var conn = mc.getConnection();
                if (conn == null) {
                    throw new IllegalArgumentException("inject needs a world/server connection");
                }
                // Same path as a real server line (incl. Fabric's chat events and action-bar handling);
                // handled locally, nothing is sent.
                conn.handleSystemChat(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                        Component.literal(text), overlay));
            } else {
                mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§d[bridge]§r " + text));
            }
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            o.addProperty("injected", inject);
            return o;
        });
    }

    /** Saves the current frame to {@code <gameDir>/screenshots/devbridge-*.png}; optionally returns it base64. */
    static JsonObject screenshot(int downscale, boolean base64) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Path dir = mc.gameDirectory.toPath().resolve("screenshots");
        Files.createDirectories(dir);
        Path file = dir.resolve("devbridge-" + LocalDateTime.now().format(STAMP) + ".png");
        CompletableFuture<Void> done = new CompletableFuture<>();
        int scale = Math.max(1, Math.min(8, downscale));
        mc.execute(() -> {
            try {
                Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), scale, (NativeImage img) -> {
                    try (img) {
                        img.writeToFile(file);
                        done.complete(null);
                    } catch (IOException | RuntimeException e) {
                        done.completeExceptionally(e);
                    }
                });
            } catch (RuntimeException e) {
                done.completeExceptionally(e);
            }
        });
        done.get(10, TimeUnit.SECONDS);
        JsonObject o = new JsonObject();
        o.addProperty("path", file.toAbsolutePath().toString());
        if (base64) {
            o.addProperty("mimeType", "image/png");
            o.addProperty("base64", Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
        }
        return o;
    }
}
