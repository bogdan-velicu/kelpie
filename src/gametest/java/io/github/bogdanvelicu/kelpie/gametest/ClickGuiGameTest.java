package io.github.bogdanvelicu.kelpie.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.bogdanvelicu.kelpie.config.GuiSettings;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.gui.ClickGuiScreen;
import io.github.bogdanvelicu.kelpie.gui.style.ClickGuiStyle;
import io.github.bogdanvelicu.kelpie.gui.style.StyleRegistry;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeManager;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemePresets;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * In-world test of the themed ClickGUI: theme JSON round-trip + hot reload, every style with
 * several presets (screenshots), and real simulated input in each style: search typing, module
 * toggle, settings expand, slider drag, mode cycle, boolean toggle, string-list add/remove,
 * keybind capture, panel drag persistence, and live colour editing in the theme editor.
 */
public class ClickGuiGameTest implements FabricClientGameTest {
    private static final String MOD = "Auto Experiments";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("clickgui")) {
            return;
        }
        // The test window is 854x480. (resizeWindow is avoided: it breaks the Vulkan swapchain on
        // 26.4.) GUI scale 1 gives a roomy 854x480 layout; scale 2 (427x240) is checked at the end.
        setGuiScale(context, 1);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(20);

            themeFiles(context);

            Module experiments = module(MOD);
            Module npcFinder = module("NPC Finder");

            // ── Each style with a few presets ──
            String[][] shots = {
                    {"panels", "kelpie-dark"}, {"panels", "ocean"}, {"panels", "high-contrast"}, {"panels", "monochrome"},
                    {"sidebar", "kelpie-dark"}, {"sidebar", "kelpie-light"}, {"sidebar", "midnight-purple"}, {"sidebar", "monochrome"},
                    {"spotlight", "kelpie-dark"}, {"spotlight", "terminal"}, {"spotlight", "ocean"}};
            for (String[] s : shots) {
                context.runOnClient(mc -> {
                    StyleRegistry.select(s[0]);
                    ThemeManager.select(s[1]);
                });
                openGui(context);
                context.takeScreenshot("clickgui_" + s[0] + "_" + s[1]);
                closeGui(context);
            }

            context.runOnClient(mc -> ThemeManager.select("kelpie-dark"));

            // ── Panels: search, toggle, expand, slider, mode, boolean, keybind, drag persistence ──
            context.runOnClient(mc -> StyleRegistry.select("panels"));
            openGui(context);
            context.getInput().typeChars("auto experiments");
            context.waitTicks(3);
            List<String> tags = tags(context);
            check(tags.contains("module:" + MOD), "Panels: search shows Auto Experiments");
            check(tags.stream().filter(t -> t.startsWith("module:")).count() < 10, "Panels: search filters modules");
            check(!tags.contains("panel:VISUALS"), "Panels: panels without matches are hidden");
            boolean before = experiments.isEnabled();
            click(context, "module:" + MOD, 0);
            check(experiments.isEnabled() != before, "Panels: left-click toggles the module");
            click(context, "module:" + MOD, 1);
            check(tags(context).contains("slider:" + MOD + "/Menu Delay"), "Panels: right-click expands settings");
            NumberSetting menuDelay = number(experiments, "Menu Delay");
            dragSlider(context, "slider:" + MOD + "/Menu Delay", 0.98, 0.02);
            check(menuDelay.getDouble() <= menuDelay.getMin() + 1, "Panels: dragging the slider to the left sets the minimum (" + menuDelay.getDouble() + ")");
            dragSlider(context, "slider:" + MOD + "/Menu Delay", 0.02, 0.6);
            check(menuDelay.getDouble() > 18 && menuDelay.getDouble() < 32, "Panels: slider drag to ~60% (" + menuDelay.getDouble() + ")");
            ModeSetting maxTier = (ModeSetting) setting(experiments, "Max Tier");
            int mode = maxTier.getIndex();
            click(context, "setting:" + MOD + "/Max Tier", 0);
            int next = (mode + 1) % maxTier.getOptions().length;
            // The list unrolls over ~120 ms of real time (gametest ticks run faster): wait for its options to show.
            for (int i = 0; i < 40 && !tags(context).contains("dropdown:" + next); i++) {
                context.waitTick();
            }
            check(tags(context).contains("dropdown:" + next), "Panels: a click opens the mode's options " + tags(context));
            context.takeScreenshot("clickgui_panels_dropdown");
            click(context, "dropdown:" + next, 0);
            check(maxTier.getIndex() == next && !tags(context).contains("dropdown:" + next),
                    "Panels: picking an option sets it and closes the list");
            click(context, "setting:" + MOD + "/Max Tier", 0);
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitTicks(2);
            check(!tags(context).contains("dropdown:0") && maxTier.getIndex() == next,
                    "Panels: Esc closes the options without changing the mode");
            BooleanSetting reopenTable = (BooleanSetting) setting(experiments, "Reopen Table");
            boolean wasReopening = reopenTable.isEnabled();
            click(context, "setting:" + MOD + "/Reopen Table", 0);
            check(reopenTable.isEnabled() != wasReopening, "Panels: boolean setting toggles");
            context.takeScreenshot("clickgui_panels_search_expanded");
            // Keybind capture: click the bind row, press K.
            click(context, "bind:" + MOD, 0);
            context.getInput().pressKey(InputConstants.KEY_K);
            context.waitTicks(2);
            String bound = context.computeOnClient(mc -> ClickGuiScreen.boundKeyName(experiments));
            check(bound != null && bound.toUpperCase().contains("K"), "Panels: keybind captured (" + bound + ")");
            click(context, "bind:" + MOD, 1);
            check(context.computeOnClient(mc -> ClickGuiScreen.boundKeyName(experiments)) == null, "Panels: right-click unbinds");
            // Combos: a modifier pressed and released alone is the bind; Ctrl held + Q gives "Ctrl+Q" (used in-world below).
            click(context, "bind:" + MOD, 0);
            context.getInput().pressKey(InputConstants.KEY_RALT);
            context.waitTicks(2);
            String alone = context.computeOnClient(mc -> ClickGuiScreen.boundKeyName(experiments));
            check(alone != null && !alone.contains("+"), "Panels: lone modifier binds on release (" + alone + ")");
            click(context, "bind:" + MOD, 0);
            context.getInput().holdKey(InputConstants.KEY_LCONTROL);
            context.waitTick();
            context.getInput().pressKey(InputConstants.KEY_Q);
            context.getInput().releaseKey(InputConstants.KEY_LCONTROL);
            context.waitTicks(2);
            String combo = context.computeOnClient(mc -> ClickGuiScreen.boundKeyName(experiments));
            check(combo != null && combo.startsWith("Ctrl+") && combo.toUpperCase().endsWith("Q"), "Panels: combo captured (" + combo + ")");
            // Clear the search, drag the Skills panel and check its position is persisted.
            context.runOnClient(mc -> screen(mc).searchField().set(""));
            context.waitTicks(2);
            int[] header = rect(context, "panel:SKILLS");
            check(header != null, "Panels: Skills panel header visible");
            double scale = guiScale(context);
            context.getInput().setCursorPos((header[0] + 20) * scale, (header[1] + 4) * scale);
            context.waitTick();
            context.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTick();
            context.getInput().setCursorPos((header[0] + 20 + 30) * scale, (header[1] + 4 + 12) * scale);
            context.waitTick();
            context.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTicks(2);
            int[] moved = rect(context, "panel:SKILLS");
            check(moved[0] == header[0] + 30 && moved[1] == header[1] + 12,
                    "Panels: header drag moves the panel (" + header[0] + "," + header[1] + " -> " + moved[0] + "," + moved[1] + ")");
            String saved = context.computeOnClient(mc -> GuiSettings.get("state.panels", ""));
            check(saved.contains("\"SKILLS\":{\"x\":" + moved[0] + ",\"y\":" + moved[1]), "Panels: panel position persisted: " + saved);
            click(context, "panel:SKILLS", 1);
            check(stateOf(context).contains("\"SKILLS\":{\"x\":" + moved[0] + ",\"y\":" + moved[1] + ",\"collapsed\":true"),
                    "Panels: collapsed state persisted: " + stateOf(context));
            closeGui(context);
            openGui(context);
            int[] reopened = rect(context, "panel:SKILLS");
            check(reopened[0] == moved[0] && reopened[1] == moved[1], "Panels: position restored on reopen");
            check(!tags(context).contains("module:" + MOD), "Panels: collapsed panel stays collapsed on reopen");
            click(context, "panel:SKILLS", 1);
            closeGui(context);

            // ── Sidebar: category click, search, select, right-click toggle, slider ──
            context.runOnClient(mc -> StyleRegistry.select("sidebar"));
            openGui(context);
            click(context, "category:SKILLS", 0);
            check(tags(context).contains("module:" + MOD), "Sidebar: category lists its modules");
            context.getInput().typeChars("experiments");
            context.waitTicks(3);
            tags = tags(context);
            check(tags.contains("module:" + MOD) && tags.stream().filter(t -> t.startsWith("module:")).allMatch(
                    t -> module(t.substring(7)).getName().toLowerCase().contains("experiments")
                            || matchesElsewhere(module(t.substring(7)), "experiments")),
                    "Sidebar: search lists only matches");
            before = experiments.isEnabled();
            click(context, "module:" + MOD, 0);
            check(experiments.isEnabled() == before, "Sidebar: left-click selects without toggling");
            check(tags(context).contains("slider:" + MOD + "/Menu Delay"), "Sidebar: selected module shows settings");
            click(context, "module:" + MOD, 1);
            check(experiments.isEnabled() != before, "Sidebar: right-click toggles");
            dragSlider(context, "slider:" + MOD + "/Menu Delay", 0.5, 0.0);
            check(menuDelay.getDouble() == menuDelay.getMin(), "Sidebar: slider drag to minimum (" + menuDelay.getDouble() + ")");
            context.takeScreenshot("clickgui_sidebar_search_selected");
            context.runOnClient(mc -> screen(mc).searchField().set(""));
            closeGui(context);

            // ── Spotlight: search, keyboard, string list add/remove ──
            context.runOnClient(mc -> StyleRegistry.select("spotlight"));
            openGui(context);
            context.getInput().typeChars("npc finder");
            context.waitTicks(3);
            tags = tags(context);
            check(tags.contains("module:NPC Finder"), "Spotlight: search finds NPC Finder");
            before = npcFinder.isEnabled();
            click(context, "module:NPC Finder", 0);
            check(npcFinder.isEnabled() != before, "Spotlight: left-click toggles");
            context.getInput().pressKey(InputConstants.KEY_RETURN);
            context.waitTicks(2);
            check(npcFinder.isEnabled() == before, "Spotlight: Enter toggles the highlighted result");
            click(context, "module:NPC Finder", 1);
            context.runOnClient(mc -> screen(mc).searchField().set(""));
            context.getInput().typeChars("dwarven");
            context.waitTicks(3);
            SolversGameTest.set(module("Dwarven Commissions Macro"), "Custom Mithril Spots", true);
            click(context, "module:Dwarven Commissions Macro", 1);
            StringListSetting routeNames = (StringListSetting) setting(module("Dwarven Commissions Macro"), "Mithril Spots");
            click(context, "setting:Dwarven Commissions Macro/Mithril Spots", 0);
            int n = routeNames.get().size();
            click(context, "listadd:Dwarven Commissions Macro/Mithril Spots", 0);
            context.getInput().typeChars("zz");
            context.getInput().pressKey(InputConstants.KEY_RETURN);
            context.waitTicks(2);
            check(routeNames.get().size() == n + 1 && routeNames.contains("zz"), "Spotlight: string list add (" + routeNames.get() + ")");
            context.takeScreenshot("clickgui_spotlight_expanded_list");
            click(context, "listremove:Dwarven Commissions Macro/Mithril Spots/" + n, 0);
            check(routeNames.get().size() == n && !routeNames.contains("zz"), "Spotlight: string list remove (" + routeNames.get() + ")");
            // A list with check boxes: + adds what was typed, the box switches an entry off and on.
            click(context, "module:Dwarven Commissions Macro", 1);
            context.runOnClient(mc -> screen(mc).searchField().set("mob farm"));
            context.waitTicks(3);
            click(context, "module:Mob Farm", 1);
            StringListSetting mobs = (StringListSetting) setting(module("Mob Farm"), "Mobs");
            List<String> mobsBefore = List.copyOf(mobs.get());
            int last = mobsBefore.size();
            click(context, "setting:Mob Farm/Mobs", 0);
            click(context, "listadd:Mob Farm/Mobs", 0);
            context.getInput().typeChars("Zealot");
            click(context, "listplus:Mob Farm/Mobs", 0);
            check(mobs.get().size() == last + 1 && mobs.active().contains("Zealot"), "Spotlight: + adds (" + mobs.get() + ")");
            click(context, "listtoggle:Mob Farm/Mobs/" + last, 0);
            check(mobs.contains("Zealot") && !mobs.active().contains("Zealot"), "Spotlight: box switches off (" + mobs.active() + ")");
            context.takeScreenshot("clickgui_spotlight_checkable_list");
            click(context, "listtoggle:Mob Farm/Mobs/" + last, 0);
            check(mobs.active().contains("Zealot"), "Spotlight: box switches on again");
            click(context, "listremove:Mob Farm/Mobs/" + last, 0);
            check(mobs.get().equals(mobsBefore), "Spotlight: checkable list remove (" + mobs.get() + ")");
            click(context, "module:Mob Farm", 1);
            context.runOnClient(mc -> screen(mc).searchField().set("dwarven"));
            context.waitTicks(3);
            click(context, "module:Dwarven Commissions Macro", 1);
            click(context, "module:Dwarven Commissions Macro", 1);
            SolversGameTest.set(module("Dwarven Commissions Macro"), "Custom Mithril Spots", false);
            context.runOnClient(mc -> screen(mc).searchField().set(""));
            context.getInput().typeChars("x");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            context.waitTicks(2);
            check(context.computeOnClient(mc -> mc.gui.screen() instanceof ClickGuiScreen s && s.query().isEmpty()),
                    "Esc clears the search and keeps the GUI open");

            // ── Module families: folded under the parent row, opened by its arrow, flat while searching ──
            context.runOnClient(mc -> io.github.bogdanvelicu.kelpie.gui.StyleState.of("spotlight").expanded
                    .remove("g:Commissions Macro"));
            click(context, "chip:MINING", 0);
            tags = tags(context);
            check(tags.contains("module:Commissions Macro") && tags.contains("module:Commissions Macro:group")
                    && !tags.contains("module:Dwarven Commissions Macro"), "Families: a closed group hides its children");
            click(context, "module:Commissions Macro:group", 0);
            tags = tags(context);
            check(tags.contains("module:Dwarven Commissions Macro"),
                    "Families: the arrow opens the group");
            click(context, "module:Commissions Macro:group", 0);
            check(!tags(context).contains("module:Dwarven Commissions Macro"), "Families: the arrow closes it again");
            context.getInput().typeChars("dwarven");
            context.waitTicks(3);
            check(tags(context).contains("module:Dwarven Commissions Macro"), "Families: search finds a folded child");
            context.runOnClient(mc -> screen(mc).searchField().set(""));
            click(context, "chip:ALL", 0);
            closeGui(context);

            // ── Theme editor: tabs, live colour editing via the SV square, reset preset ──
            context.runOnClient(mc -> StyleRegistry.select("panels"));
            openGui(context);
            click(context, "dock:customize", 0);
            check(context.computeOnClient(mc -> screen(mc).isEditorOpen()), "Editor opens from the dock");
            context.takeScreenshot("clickgui_editor_themes");
            click(context, "editor:theme:midnight-purple", 0);
            check(context.computeOnClient(mc -> ThemeManager.current().id).equals("midnight-purple"), "Editor: theme picked");
            click(context, "editor:style:sidebar", 0);
            check(context.computeOnClient(mc -> StyleRegistry.current().id()).equals("sidebar"), "Editor: style picked");
            click(context, "editor:theme:kelpie-dark", 0);
            click(context, "editor:tab:colours", 0);
            click(context, "editor:color:accent", 0);
            int accentBefore = context.computeOnClient(mc -> ThemeManager.current().color(ThemeColor.ACCENT));
            int[] sv = rect(context, "editor:sv");
            context.getInput().setCursorPos((sv[0] + sv[2] * 0.9) * scale, (sv[1] + sv[3] * 0.1) * scale);
            context.waitTick();
            context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTicks(2);
            int[] hue = rect(context, "editor:hue");
            context.getInput().setCursorPos((hue[0] + hue[2] / 2.0) * scale, (hue[1] + hue[3] * 0.33) * scale);
            context.waitTick();
            context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTicks(3);
            int accentAfter = context.computeOnClient(mc -> ThemeManager.current().color(ThemeColor.ACCENT));
            check(accentAfter != accentBefore, "Editor: SV/hue picking changes the accent live");
            check(context.computeOnClient(mc -> ThemeManager.isDirty()), "Editor: edit marks the theme dirty");
            context.takeScreenshot("clickgui_editor_colours");
            click(context, "editor:tab:layout", 0);
            context.takeScreenshot("clickgui_editor_layout");
            click(context, "editor:reset", 0);
            int accentReset = context.computeOnClient(mc -> ThemeManager.current().color(ThemeColor.ACCENT));
            check(accentReset == ThemePresets.get("kelpie-dark").color(ThemeColor.ACCENT), "Editor: Reset preset restores the accent");
            click(context, "editor:close", 0);
            check(!context.computeOnClient(mc -> screen(mc).isEditorOpen()), "Editor closes");
            closeGui(context);

            // Large GUI scale: 854x480 at scale 2 (427x240 GUI pixels) must still lay out.
            setGuiScale(context, 2);
            for (ClickGuiStyle s : StyleRegistry.all()) {
                context.runOnClient(mc -> StyleRegistry.select(s.id()));
                openGui(context);
                context.takeScreenshot("clickgui_small_" + s.id());
                closeGui(context);
            }
            setGuiScale(context, 0);

            // Combo in world: plain Q still drops one and leaves the Ctrl+Q bind alone; Ctrl+Q toggles the module
            // and vanilla never sees it (no stack drop).
            world.getServer().runOnServer(srv -> {
                var p = srv.getPlayerList().getPlayers().get(0);
                p.getInventory().setSelectedSlot(0);
                p.getInventory().setItem(0, new ItemStack(Items.STICK, 16));
            });
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(3);
            boolean wasOn = context.computeOnClient(mc -> experiments.isEnabled());
            context.getInput().pressKey(InputConstants.KEY_Q);
            context.waitTicks(5);
            check(context.computeOnClient(mc -> experiments.isEnabled()) == wasOn, "Combo: plain Q does not toggle a Ctrl+Q bind");
            check(sticks(world) == 15, "Combo: plain Q still drops one (" + sticks(world) + ")");
            context.getInput().holdKey(InputConstants.KEY_LCONTROL);
            context.waitTick();
            context.getInput().pressKey(InputConstants.KEY_Q);
            context.getInput().releaseKey(InputConstants.KEY_LCONTROL);
            context.waitTicks(5);
            check(context.computeOnClient(mc -> experiments.isEnabled()) != wasOn, "Combo: Ctrl+Q toggles the module");
            check(sticks(world) == 15, "Combo: Ctrl+Q is hidden from vanilla (" + sticks(world) + ")");
            context.runOnClient(mc -> {
                KeybindManager.mappingFor(experiments).setKey(InputConstants.UNKNOWN);
                KeyMapping.resetMapping();
                KeybindManager.setModifiers(experiments, 0);
            });
            world.getServer().runOnServer(srv -> srv.getPlayerList().getPlayers().get(0).getInventory().clearContent());

            // Clashes: two toggle keys on one key are reported together; a Ctrl combo on the same key is not a clash.
            List<String> clash = context.computeOnClient(mc -> {
                // Any real key works; the inventory key's value is right for both input backends (GLFW/SDL).
                InputConstants.Key j = ((io.github.bogdanvelicu.kelpie.mixin.KeyMappingAccessor) mc.options.keyInventory).kelpie$getKey();
                KeybindManager.mappingFor(experiments).setKey(j);
                KeybindManager.mappingFor(npcFinder).setKey(j);
                KeyMapping.resetMapping();
                return KeybindManager.clashes();
            });
            check(clash.size() == 1 && clash.get(0).contains(experiments.getName()) && clash.get(0).contains(npcFinder.getName()),
                    "Clash: two modules on one key are reported " + clash);
            List<String> comboClash = context.computeOnClient(mc -> {
                KeybindManager.setModifiers(experiments, KeybindManager.CTRL);
                return KeybindManager.clashes();
            });
            check(comboClash.isEmpty(), "Clash: a Ctrl combo and the plain key do not clash " + comboClash);
            context.runOnClient(mc -> {
                KeybindManager.setModifiers(experiments, 0);
                KeybindManager.mappingFor(experiments).setKey(InputConstants.UNKNOWN);
                KeybindManager.mappingFor(npcFinder).setKey(InputConstants.UNKNOWN);
                KeyMapping.resetMapping();
            });

            // Leave things as they were.
            context.runOnClient(mc -> {
                experiments.setEnabled(false);
                npcFinder.setEnabled(false);
                StyleRegistry.select("panels");
                ThemeManager.select("kelpie-dark");
            });
        }
        System.out.println("[clickgui-gametest] PASS");
    }

    // ── Theme files: presets on disk, JSON round-trip, partial theme defaults, hot reload ──

    private static void themeFiles(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            Path dir = ThemeManager.directory();
            for (String id : ThemePresets.ids()) {
                check(Files.exists(dir.resolve(id + ".json")), "preset file written: " + id);
                Theme t = ThemePresets.get(id);
                String json = t.toJson();
                List<String> warnings = new ArrayList<>();
                Theme back = Theme.fromJson(id, json, warnings);
                check(warnings.isEmpty(), "round-trip has no warnings: " + warnings);
                check(back.toJson().equals(json), "theme JSON round-trips: " + id);
            }
            List<String> warnings = new ArrayList<>();
            Theme partial = Theme.fromJson("partial",
                    "{\"name\":\"Partial\",\"colors\":{\"accent\":\"#FF0000\",\"text\":\"nope\"},\"layout\":{\"panelRadius\":99,\"headerStyle\":\"gradient\"}}",
                    warnings);
            check(partial.color(ThemeColor.ACCENT) == 0xFFFF0000, "partial theme: #RRGGBB is opaque");
            check(partial.panelRadius == 10, "partial theme: out-of-range number clamped");
            check(partial.headerStyle == Theme.HeaderStyle.GRADIENT, "partial theme: enum parsed");
            check(partial.color(ThemeColor.TEXT) == new Theme().color(ThemeColor.TEXT), "partial theme: bad colour keeps default");
            check(warnings.size() == 1, "partial theme: one warning for the bad colour: " + warnings);

            // Hot reload: the player drops a new file in and presses Reload.
            Theme custom = ThemePresets.get("ocean");
            custom.name = "Gametest Theme";
            custom.setColor(ThemeColor.ACCENT, 0xFF12AB34);
            Path f = dir.resolve("gametest-theme.json");
            try {
                Files.writeString(f, custom.toJson(), StandardCharsets.UTF_8);
                ThemeManager.reload();
                ThemeManager.select("gametest-theme");
                check(ThemeManager.current().name.equals("Gametest Theme"), "hot reload picks up a new theme file");
                check(ThemeManager.current().color(ThemeColor.ACCENT) == 0xFF12AB34, "hot reloaded accent");
                check(GuiSettings.get("theme", "").equals("gametest-theme"), "theme choice persisted to config");
                // Edit the file on disk and reload again.
                Files.writeString(f, custom.toJson().replace("#12AB34", "#00FF00"), StandardCharsets.UTF_8);
                ThemeManager.reload();
                check(ThemeManager.current().color(ThemeColor.ACCENT) == 0xFF00FF00, "reload re-reads an edited file");
                Files.delete(f);
                ThemeManager.reload();
                check(ThemeManager.current().id.equals(ThemePresets.DEFAULT_ID), "deleted theme falls back to Kelpie Dark");
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    // ── Helpers ──

    private static void setGuiScale(ClientGameTestContext context, int scale) {
        context.runOnClient(mc -> {
            mc.options.guiScale().set(scale);
            mc.resizeGui();
        });
        context.waitTicks(3);
    }

    private static void openGui(ClientGameTestContext context) {
        context.setScreen(ClickGuiScreen::new);
        context.waitForScreen(ClickGuiScreen.class);
        context.getInput().setCursorPos(2, 2);
        context.waitTicks(12); // open animation
    }

    private static void closeGui(ClientGameTestContext context) {
        context.setScreen(() -> null);
        context.waitTicks(2);
    }

    private static String stateOf(ClientGameTestContext context) {
        return context.computeOnClient(mc -> GuiSettings.get("state.panels", ""));
    }

    private static ClickGuiScreen screen(net.minecraft.client.Minecraft mc) {
        if (mc.gui.screen() instanceof ClickGuiScreen s) {
            return s;
        }
        throw new AssertionError("ClickGUI is not open");
    }

    private static double guiScale(ClientGameTestContext context) {
        return context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
    }

    private static List<String> tags(ClientGameTestContext context) {
        return context.computeOnClient(mc -> screen(mc).hitTags());
    }

    private static int[] rect(ClientGameTestContext context, String tag) {
        return context.computeOnClient(mc -> screen(mc).hitRect(tag));
    }

    private static void click(ClientGameTestContext context, String tag, int button) {
        int[] r = rect(context, tag);
        if (r == null) {
            throw new AssertionError("no clickable region '" + tag + "' (have: " + tags(context) + ")");
        }
        double s = guiScale(context);
        context.getInput().setCursorPos((r[0] + r[2] / 2.0) * s, (r[1] + r[3] / 2.0) * s);
        context.waitTick();
        context.getInput().pressMouse(button == 0 ? com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
                : com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT); // other numbers on 26.4 than on 26.2
        context.waitTicks(3);
    }

    private static void dragSlider(ClientGameTestContext context, String tag, double from, double to) {
        int[] r = rect(context, tag);
        if (r == null) {
            throw new AssertionError("no slider '" + tag + "'");
        }
        double s = guiScale(context);
        double cy = (r[1] + r[3] - 3) * s;
        context.getInput().setCursorPos((r[0] + r[2] * from) * s, cy);
        context.waitTick();
        context.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        context.getInput().setCursorPos((r[0] + r[2] * (from + to) / 2) * s, cy);
        context.waitTick();
        context.getInput().setCursorPos((r[0] + r[2] * to) * s, cy);
        context.waitTick();
        context.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(3);
    }

    private static boolean matchesElsewhere(Module m, String q) {
        if (m.getDescription() != null && m.getDescription().toLowerCase().contains(q)) {
            return true;
        }
        if (m.getCategory().getDisplayName().toLowerCase().contains(q)) {
            return true;
        }
        for (Setting<?> s : m.getSettings()) {
            if (s.getName().toLowerCase().contains(q)) {
                return true;
            }
        }
        return false;
    }

    private static Module module(String name) {
        for (Module m : ModuleManager.getModules()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        throw new AssertionError("module not found: " + name);
    }

    private static Setting<?> setting(Module m, String name) {
        for (Setting<?> s : m.getSettings()) {
            if (s.getName().equals(name)) {
                return s;
            }
        }
        throw new AssertionError("setting not found: " + m.getName() + "/" + name);
    }

    private static NumberSetting number(Module m, String name) {
        return (NumberSetting) setting(m, name);
    }

    private static int sticks(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(srv -> srv.getPlayerList().getPlayers().get(0).getInventory().getItem(0).getCount());
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
        System.out.println("[clickgui-gametest] OK " + message);
    }
}
