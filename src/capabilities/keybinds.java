package capabilities;

import com.pyjavabridge.client.capabilities.CommandContext;
import com.pyjavabridge.client.runtime.ClientRuntime;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;

import java.util.Map;

public final class keybinds {
    private keybinds() { }

    public static Object register(CommandContext context, Map<String, Object> args) {
        String bind = args.get("bind") == null ? "" : String.valueOf(args.get("bind"));
        String key = args.get("key") == null ? "" : String.valueOf(args.get("key"));

        if (bind.isBlank()) {
            return context.fail("bind is required", "INVALID_BIND");
        }

        int keyCode = ClientRuntime.parseKeyCode(key);
        if (keyCode < 0) {
            return context.fail("Invalid key: " + key, "INVALID_KEY");
        }

        KeyBinding.Category category;
        try {
            category = null;

            // Try to find a static factory that takes a single String and returns Category
            for (java.lang.reflect.Method m : KeyBinding.Category.class.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == String.class
                        && KeyBinding.Category.class.isAssignableFrom(m.getReturnType())) {

                            m.setAccessible(true);
                    category = (KeyBinding.Category) m.invoke(null, "category.pjb");
                    break;
                }
            }

            // Fallback: try a single-String constructor
            if (category == null) {
                for (java.lang.reflect.Constructor<?> ctor : KeyBinding.Category.class.getDeclaredConstructors()) {
                    if (ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0] == String.class) {
                        ctor.setAccessible(true);

                        category = (KeyBinding.Category) ctor.newInstance("category.pjb");
                        break;
                    }
                }
            }
            if (category == null)
                throw new RuntimeException("Unable to construct KeyBinding.Category for category.pjb");

        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }

        KeyBinding keyBinding = new KeyBinding(
                "key.pjb." + bind,
                InputUtil.Type.KEYSYM,
                keyCode,
                category);

        KeyBindingHelper.registerKeyBinding(keyBinding);
        context.runtime().keybinds().put(bind, keyBinding);

        return ClientRuntime.ok(Map.of("bind", bind, "key", key, "key_code", keyCode));
    }

    public static Object unregister(CommandContext context, Map<String, Object> args) {
        String bind = args.get("bind") == null ? "" : String.valueOf(args.get("bind"));

        if (bind.isBlank()) {
            return context.fail("bind is required", "INVALID_BIND");
        }

        context.runtime().keybindSubscriptions().remove(bind);
        context.runtime().keybinds().remove(bind);

        return ClientRuntime.ok(Map.of("bind", bind));
    }
}
