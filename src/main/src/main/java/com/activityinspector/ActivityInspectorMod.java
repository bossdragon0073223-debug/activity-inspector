package com.activityinspector;

import com.activityinspector.gui.InspectorScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class ActivityInspectorMod implements ClientModInitializer {
    private static KeyBinding openKey;
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        Config.load();

        // Both keys show up in Options > Controls > Key Binds and can be rebound there.
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("activity-inspector", "keys"));
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
            "key.activity-inspector.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, category));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
            "key.activity-inspector.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));

        ClientChunkEvents.CHUNK_LOAD.register(Inspector::onChunkLoad);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Inspector.clear());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new InspectorScreen());
            }
            while (toggleKey.wasPressed()) {
                Config.enabled = !Config.enabled;
                Config.save();
            }
            Inspector.tick(client);
        });

        HudRenderCallback.EVENT.register((ctx, tickCounter) ->
            Overlay.render(ctx, tickCounter.getTickProgress(false)));
    }
}
