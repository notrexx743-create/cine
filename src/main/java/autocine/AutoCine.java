package autocine;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class AutoCine implements ClientModInitializer {
    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autocine." + name, InputConstants.Type.KEYSYM, code, KeyMapping.Category.MISC));
    }

    @Override
    public void onInitializeClient() {
        KeyMapping toggle = key("toggle", GLFW.GLFW_KEY_F6);
        KeyMapping next = key("next", GLFW.GLFW_KEY_F7);
        KeyMapping target = key("target", GLFW.GLFW_KEY_F8);
        KeyMapping hold = key("hold", GLFW.GLFW_KEY_F9);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null || client.player == null) {
                Director.stop();
                return;
            }
            while (toggle.consumeClick()) Director.toggle();
            while (next.consumeClick()) Director.nextShot();
            while (target.consumeClick()) Director.nextTarget();
            while (hold.consumeClick()) Director.toggleHold();
        });
    }
}
