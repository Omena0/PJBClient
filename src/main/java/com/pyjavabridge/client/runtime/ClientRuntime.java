package com.pyjavabridge.client.runtime;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.texture.NativeImageBackedTexture;
import capabilities.runtime.TextureHelper;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import com.pyjavabridge.client.PjbClientMod;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import java.nio.DoubleBuffer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;

public class ClientRuntime {
    private com.pyjavabridge.client.sandbox.SandboxManager sandboxManager;
    private com.pyjavabridge.client.net.ClientPacketRouter packetRouter;
    private com.pyjavabridge.client.net.ClientNetworkBridge clientNetworkBridge;

    public void setSandboxManager(com.pyjavabridge.client.sandbox.SandboxManager sandboxManager) {
        this.sandboxManager = sandboxManager;
    }

    public com.pyjavabridge.client.sandbox.SandboxManager getSandboxManager() {
        return sandboxManager;
    }

    public void setPacketRouter(com.pyjavabridge.client.net.ClientPacketRouter packetRouter) {
        this.packetRouter = packetRouter;
    }

    public com.pyjavabridge.client.net.ClientPacketRouter getPacketRouter() {
        return packetRouter;
    }

    public void setClientNetworkBridge(com.pyjavabridge.client.net.ClientNetworkBridge clientNetworkBridge) {
        this.clientNetworkBridge = clientNetworkBridge;
    }

    public com.pyjavabridge.client.net.ClientNetworkBridge getClientNetworkBridge() {
        return clientNetworkBridge;
    }

    public net.minecraft.entity.player.PlayerEntity getLastServerPlayer() {
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        return mc == null ? null : mc.player;
    }

    private String serverId;

    public void setServerId(String id) { this.serverId = id; }
    public String getServerId() { return this.serverId; }

    public void dispatchChatEvent(net.minecraft.text.Text message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        try {
            if (message == null) payload.put("text", "");
            else payload.put("text", message.getString());
        } catch (Throwable t) {
            payload.put("text", "");
        }
        for (RegisteredScript s : scripts.values()) {
            try {
                if (sandboxManager != null) {
                    try { sandboxManager.dispatchEvent(s, "chat", payload, null); } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
    }

    public void dispatchCommandEvent(String commandName, java.util.List<String> args, String raw) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", commandName == null ? "" : commandName);
        payload.put("args", args == null ? java.util.List.of() : args);
        payload.put("raw", raw == null ? "" : raw);
        if (sandboxManager != null) {
            for (RegisteredScript s : scripts.values()) {
                try { sandboxManager.dispatchEvent(s, "command", payload, commandName); } catch (Throwable ignored) {}
            }
        }
    }

    public void onDisconnect() {
        if (sandboxManager != null) {
            try { sandboxManager.destroyAll(); } catch (Throwable ignored) {}
        }
        try { scripts.clear(); } catch (Throwable ignored) {}
        menus.clear();
        draw2dLines.clear();
        draw2dRects.clear();
        draw2dCircles.clear();
        text2dComponents.clear();
        image2dComponents.clear();
        draw3dLines.clear();
        draw3dRects.clear();
        draw3dBalls.clear();
        animations.clear();
    }

    public Map<String, Object> registerScript(String name, String source, boolean autoStart, Map<String, Object> metadata) {
        if (sandboxManager != null) {
            try {
                sandboxManager.create(name, source, null, "js", autoStart, metadata);
                if (autoStart) {
                    sandboxManager.start(name);
                }
                return ClientRuntime.ok(java.util.Map.of("script", name, "registered", true));
            } catch (Exception e) {
                return ClientRuntime.fail(e.getMessage(), "ERROR");
            }
        }
        scripts.put(name, new RegisteredScript(name, source, metadata == null ? Map.of() : metadata, autoStart));
        return ClientRuntime.ok(Map.of("script", name));
    }

    public double getNumericProperty(String targetHandle, String property, double fallback) {
        if (targetHandle == null || property == null) return fallback;
        for (Menu m : menus.values()) {
            Component c = m.components().get(targetHandle);
            if (c == null) continue;
            switch (property) {
                case "x": return c.x;
                case "y": return c.y;
                case "w": return c.w;
                case "h": return c.h;
                case "value":
                    if (c instanceof SliderComponent sc) return sc.value;
                    if (c instanceof SpinnerComponent sp) return sp.value;
                    if (c instanceof ProgressComponent pc) return pc.progress;
                    return fallback;
                case "progress":
                    if (c instanceof ProgressComponent pc2) return pc2.progress;
                    return fallback;
                case "min":
                    if (c instanceof SliderComponent sc2) return sc2.min;
                    return fallback;
                case "max":
                    if (c instanceof SliderComponent sc3) return sc3.max;
                    return fallback;
                case "color":
                    if (c instanceof ColorPickerComponent cp) return cp.color;
                    return fallback;
                default: return fallback;
            }
        }

        Menu m = menus.get(targetHandle);
        if (m != null) {
            switch (property) {
                case "posX": return m.posX;
                case "posY": return m.posY;
                case "widthNorm": return m.widthNorm;
                case "heightNorm": return m.heightNorm;
                default: return fallback;
            }
        }

        return fallback;
    }

    private final java.util.Map<String, Animation> animations = new java.util.LinkedHashMap<>();
    private long animationIdCounter = 0;

    private static class Animation {
        String id;
        String targetHandle;
        String property;
        double from;
        double to;
        long durationMs;
        String easing;
        long startMs;
        boolean loop;
        boolean pingpong;
    }

    public String startAnimation(String target, String property, double from, double to, long durationMs, String easing, boolean loop, boolean pingpong) {
        String id = "anim-" + (++animationIdCounter);
        Animation a = new Animation();
        a.id = id;
        a.targetHandle = target;
        a.property = property;
        a.from = from;
        a.to = to;
        a.durationMs = durationMs;
        a.easing = easing == null ? "linear" : easing;
        a.startMs = System.currentTimeMillis();
        a.loop = loop;
        a.pingpong = pingpong;
        animations.put(id, a);
        return id;
    }

    public boolean stopAnimation(String id) {
        return animations.remove(id) != null;
    }

    public boolean startAudioStream(String streamId, int sampleRate, int channels) {
        return true;
    }

    public boolean stopAudioStream(String streamId) {
        return true;
    }

    public boolean setAudioStreamVolume(String streamId, float volume) {
        return true;
    }

    public boolean pauseAudioStream(String streamId) {
        return true;
    }

    public boolean resumeAudioStream(String streamId) {
        return true;
    }

    public void pushAudioStreamChunk(String streamId, byte[] data) {
        // best-effort; audio streaming handled by server/client audio bridge
    }

    private final java.util.Set<Integer> mouseButtonSubscriptions = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public java.util.Set<Integer> mouseButtonSubscriptions() {
        return mouseButtonSubscriptions;
    }

    private boolean mouseMoveSubscribed = false;
    private long mouseMoveThrottleMs = 0L;
    private long lastMouseMoveMs = 0L;

    public void setMouseMoveSubscribed(boolean value) {
        mouseMoveSubscribed = value;
    }

    public boolean mouseMoveSubscribed() {
        return mouseMoveSubscribed;
    }

    public void setMouseMoveThrottleMs(long ms) {
        mouseMoveThrottleMs = Math.max(0L, ms);
    }

    public long mouseMoveThrottleMs() {
        return mouseMoveThrottleMs;
    }

    public boolean shouldEmitMouseMove(long nowMs) {
        if (!mouseMoveSubscribed) return false;
        if (nowMs - lastMouseMoveMs < mouseMoveThrottleMs) return false;
        lastMouseMoveMs = nowMs;
        return true;
    }
    private final AtomicLong idCounter = new AtomicLong(1L);
    // Guard to prevent re-entrant HUD rendering which can occur if
    // script code mutates the HUD (e.g., adding chat messages) while
    // the HUD is being rendered. Without this guard, such mutations
    // can trigger nested render calls and lead to StackOverflowError.
    private final AtomicBoolean inHudRender = new AtomicBoolean(false);

    // Instrumentation: remember last seen text2d component count so we
    // only log when it changes (avoids spamming the log each frame).
    private static volatile int lastText2dCount = -1;

    private final Map<String, Line2D> draw2dLines = new ConcurrentHashMap<>();
    private final Map<String, Rect2D> draw2dRects = new ConcurrentHashMap<>();
    private final Map<String, Circle2D> draw2dCircles = new ConcurrentHashMap<>();

    private final Map<String, Line3D> draw3dLines = new ConcurrentHashMap<>();
    private final Map<String, Rect3D> draw3dRects = new ConcurrentHashMap<>();
    private final Map<String, Ball3D> draw3dBalls = new ConcurrentHashMap<>();

    private final Map<String, TextComponent2D> text2dComponents = new ConcurrentHashMap<>();
    private final Map<String, ImageComponent2D> image2dComponents = new ConcurrentHashMap<>();
    private final Map<String, TextComponent3D> text3dComponents = new ConcurrentHashMap<>();
    private final Map<String, ImageComponent3D> image3dComponents = new ConcurrentHashMap<>();

    private final Map<String, Identifier> dynamicTextures = new ConcurrentHashMap<>();

    private final Set<Integer> keydownKeys = ConcurrentHashMap.newKeySet();
    private final Set<Integer> keyupKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> keybindSubscriptions = ConcurrentHashMap.newKeySet();
    private final Map<Integer, Boolean> lastKeyStates = new ConcurrentHashMap<>();

    // Common typing keys to watch when a textbox is focused
    private static final int[] TYPING_KEYS = new int[] {
        GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_F, GLFW.GLFW_KEY_G,
        GLFW.GLFW_KEY_H, GLFW.GLFW_KEY_I, GLFW.GLFW_KEY_J, GLFW.GLFW_KEY_K, GLFW.GLFW_KEY_L, GLFW.GLFW_KEY_M, GLFW.GLFW_KEY_N,
        GLFW.GLFW_KEY_O, GLFW.GLFW_KEY_P, GLFW.GLFW_KEY_Q, GLFW.GLFW_KEY_R, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_T, GLFW.GLFW_KEY_U,
        GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_Y, GLFW.GLFW_KEY_Z,
        GLFW.GLFW_KEY_0, GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_5, GLFW.GLFW_KEY_6,
        GLFW.GLFW_KEY_7, GLFW.GLFW_KEY_8, GLFW.GLFW_KEY_9,
        GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_PERIOD, GLFW.GLFW_KEY_COMMA, GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_EQUAL,
        GLFW.GLFW_KEY_SLASH, GLFW.GLFW_KEY_SEMICOLON, GLFW.GLFW_KEY_APOSTROPHE, GLFW.GLFW_KEY_LEFT_BRACKET, GLFW.GLFW_KEY_RIGHT_BRACKET,
        GLFW.GLFW_KEY_BACKSLASH
    };

    private final Map<String, KeyBinding> keybinds = new ConcurrentHashMap<>();

    private final ConcurrentLinkedQueue<Map<String, Object>> outboundData = new ConcurrentLinkedQueue<>();

    private final Map<String, RegisteredScript> scripts = new ConcurrentHashMap<>();

    // UI menus keyed by handle
    private final Map<String, Menu> menus = new ConcurrentHashMap<>();
    // Optional tooltips keyed by component handle
    private final Map<String, String> tooltips = new ConcurrentHashMap<>();

    // Mouse state for click detection
    private volatile boolean lastLeftMouseDown = false;
    private volatile double lastMouseX = 0.0;
    private volatile double lastMouseY = 0.0;
    // Pressed/dragging/focus component handles
    private volatile String pressedComponentHandle = null;
    private volatile String draggingComponentHandle = null;
    private volatile String focusedTextBoxHandle = null;

    // Active permission prompts keyed by request id
    private final Map<Integer, PermissionPrompt> permissionPrompts = new ConcurrentHashMap<>();
    private final java.util.Deque<Integer> permissionPromptQueue = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private volatile Integer activePermissionPrompt = null;

    private volatile boolean networkCustomRecvSubscribed = false;
    private volatile Map<String, Object> lastIncomingCustomData = Map.of();

    public String newHandle(String prefix) {
        return prefix + ":" + idCounter.getAndIncrement();
    }

    public Map<String, Line2D> draw2dLines() {
        return draw2dLines;
    }

    public Map<String, Rect2D> draw2dRects() {
        return draw2dRects;
    }

    public Map<String, Circle2D> draw2dCircles() {
        return draw2dCircles;
    }

    public Map<String, Line3D> draw3dLines() {
        return draw3dLines;
    }

    public Map<String, Rect3D> draw3dRects() {
        return draw3dRects;
    }

    public Map<String, Ball3D> draw3dBalls() {
        return draw3dBalls;
    }

    public Map<String, TextComponent2D> text2dComponents() {
        return text2dComponents;
    }

    public Map<String, ImageComponent2D> image2dComponents() {
        return image2dComponents;
    }

    public Map<String, TextComponent3D> text3dComponents() {
        return text3dComponents;
    }

    public Map<String, ImageComponent3D> image3dComponents() {
        return image3dComponents;
    }

    public Map<String, Identifier> dynamicTextures() {
        return dynamicTextures;
    }

    public Set<Integer> keydownKeys() {
        return keydownKeys;
    }

    public Set<Integer> keyupKeys() {
        return keyupKeys;
    }

    public Set<String> keybindSubscriptions() {
        return keybindSubscriptions;
    }

    public Map<Integer, Boolean> lastKeyStates() {
        return lastKeyStates;
    }

    public Map<String, KeyBinding> keybinds() {
        return keybinds;
    }

    public Map<String, RegisteredScript> scripts() {
        return scripts;
    }

    public Map<String, Menu> menus() { return menus; }

    public double mouseX() { return lastMouseX; }
    public double mouseY() { return lastMouseY; }

    public static final class Menu {
        public final String handle;
        public String title;
        public double widthNorm;
        public double heightNorm;
        public volatile boolean visible;
        public volatile double posX;
        public volatile double posY;
        public volatile boolean modal;
        public Map<String, Component> components;
        public int zIndex;

        public Menu(String handle, String title, double widthNorm, double heightNorm, boolean visible, double posX, double posY, boolean modal, Map<String, Component> components, int zIndex) {
            this.handle = handle;
            this.title = title;
            this.widthNorm = widthNorm;
            this.heightNorm = heightNorm;
            this.visible = visible;
            this.posX = posX;
            this.posY = posY;
            this.modal = modal;
            this.components = components;
            this.zIndex = zIndex;
        }

        public String handle() { return handle; }
        public String title() { return title; }
        public double widthNorm() { return widthNorm; }
        public double heightNorm() { return heightNorm; }
        public boolean visible() { return visible; }
        public double posX() { return posX; }
        public double posY() { return posY; }
        public boolean modal() { return modal; }
        public Map<String, Component> components() { return components; }
        public int zIndex() { return zIndex; }
    }

    public static abstract class Component {
        public final String handle;
        public final String type;
        public volatile double x, y, w, h; // relative to menu (0..1)
        public volatile boolean enabled = true;
        public Component(String handle, String type, double x, double y, double w, double h) { this.handle = handle; this.type = type; this.x = x; this.y = y; this.w = w; this.h = h; }
    }

    public static final class ButtonComponent extends Component {
        public volatile String text;
        public ButtonComponent(String handle, String text, double x, double y, double w, double h) { super(handle, "button", x,y,w,h); this.text = text; }
    }

    public static final class LabelComponent extends Component {
        public volatile String text;
        public LabelComponent(String handle, String text, double x, double y, double w, double h) { super(handle, "label", x,y,w,h); this.text = text; }
    }

    public static final class CheckboxComponent extends Component {
        public volatile boolean checked;
        public CheckboxComponent(String handle, boolean checked, double x, double y, double w, double h) { super(handle, "checkbox", x,y,w,h); this.checked = checked; }
    }

    public static final class SliderComponent extends Component {
        public volatile double min, max, value; public volatile boolean vertical;
        public SliderComponent(String handle, double min, double max, double value, boolean vertical, double x, double y, double w, double h) { super(handle, "slider", x,y,w,h); this.min = min; this.max = max; this.value = value; this.vertical = vertical; }
    }

    public static final class TextBoxComponent extends Component {
        public volatile String text;
        public volatile boolean focused = false;
        public TextBoxComponent(String handle, String text, double x, double y, double w, double h) { super(handle, "textbox", x,y,w,h); this.text = text; }
    }

    public static final class ProgressComponent extends Component {
        public volatile double progress;
        public ProgressComponent(String handle, double progress, double x, double y, double w, double h) { super(handle, "progress", x,y,w,h); this.progress = progress; }
    }

    // Dropdown/select component
    public static final class DropdownComponent extends Component {
        public volatile List<String> items;
        public volatile int selectedIndex;
        public volatile boolean open;
        public DropdownComponent(String handle, List<String> items, int selectedIndex, double x, double y, double w, double h) {
            super(handle, "dropdown", x, y, w, h);
            this.items = items == null ? new ArrayList<>() : new ArrayList<>(items);
            this.selectedIndex = Math.max(0, Math.min(this.items.size() - 1, selectedIndex < 0 ? 0 : selectedIndex));
            this.open = false;
        }
    }

    // ListBox component (scrollable list)
    public static final class ListBoxComponent extends Component {
        public volatile List<String> items;
        public volatile int selectedIndex;
        public volatile double scroll; // 0..1
        public ListBoxComponent(String handle, List<String> items, int selectedIndex, double x, double y, double w, double h) {
            super(handle, "listbox", x, y, w, h);
            this.items = items == null ? new ArrayList<>() : new ArrayList<>(items);
            this.selectedIndex = Math.max(0, Math.min(this.items.size() - 1, selectedIndex < 0 ? 0 : selectedIndex));
            this.scroll = 0.0;
        }
    }

    // Menu image component
    public static final class MenuImageComponent extends Component {
        public volatile Identifier texture;
        public MenuImageComponent(String handle, Identifier texture, double x, double y, double w, double h) { super(handle, "image", x,y,w,h); this.texture = texture; }
    }

    // Icon button (image + optional text)
    public static final class IconButtonComponent extends Component {
        public volatile Identifier texture;
        public volatile String text;
        public IconButtonComponent(String handle, Identifier texture, String text, double x, double y, double w, double h) { super(handle, "iconbutton", x,y,w,h); this.texture = texture; this.text = text; }
    }

    // Toggle switch (visual variant of checkbox)
    public static final class ToggleComponent extends Component {
        public volatile boolean on;
        public ToggleComponent(String handle, boolean on, double x, double y, double w, double h) { super(handle, "toggle", x,y,w,h); this.on = on; }
    }

    // Numeric spinner
    public static final class SpinnerComponent extends Component {
        public volatile double min, max, step, value;
        public SpinnerComponent(String handle, double min, double max, double step, double value, double x, double y, double w, double h) { super(handle, "spinner", x,y,w,h); this.min = min; this.max = max; this.step = step; this.value = value; }
    }

    // Color picker (simple swatch + slider)
    public static final class ColorPickerComponent extends Component {
        public volatile int color; // packed RGB
        public ColorPickerComponent(String handle, int color, double x, double y, double w, double h) { super(handle, "colorpicker", x,y,w,h); this.color = color; }
    }

    // Canvas for free drawing
    public static final class CanvasComponent extends Component {
        public volatile List<List<double[]>> strokes = new ArrayList<>();
        public CanvasComponent(String handle, double x, double y, double w, double h) { super(handle, "canvas", x,y,w,h); }
    }

    // Tabs component
    public static final class TabsComponent extends Component {
        public volatile List<String> tabs = new ArrayList<>();
        public volatile int activeIndex = 0;
        public TabsComponent(String handle, List<String> tabs, int activeIndex, double x, double y, double w, double h) { super(handle, "tabs", x,y,w,h); this.tabs = tabs == null ? new ArrayList<>() : new ArrayList<>(tabs); this.activeIndex = Math.max(0, Math.min(this.tabs.size()-1, activeIndex)); }
    }

    // Panel / container (placeholder for layout)
    public static final class PanelComponent extends Component {
        public volatile double scroll = 0.0;
        public PanelComponent(String handle, double x, double y, double w, double h) { super(handle, "panel", x,y,w,h); }
    }

    private String createMenuInternal(String title, double widthNorm, double heightNorm, boolean modal) {
        String handle = newHandle("menu");
        Menu m = new Menu(handle, title == null ? "" : title, widthNorm, heightNorm, false, 0.0, 0.0, modal, new ConcurrentHashMap<>(), menus.size());
        menus.put(handle, m);
        return handle;
    }

    public String createMenu(String title, double widthNorm, double heightNorm, boolean modal) {
        return createMenuInternal(title, widthNorm, heightNorm, modal);
    }

    public String addButtonInternal(String menuHandle, String text, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        ButtonComponent b = new ButtonComponent(ch, text == null ? "" : text, x, y, w, h);
        m.components.put(ch, b);
        return ch;
    }

    public String addLabelInternal(String menuHandle, String text, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        LabelComponent c = new LabelComponent(ch, text == null ? "" : text, x,y,w,h);
        m.components.put(ch, c);
        return ch;
    }

    public String addCheckboxInternal(String menuHandle, boolean checked, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        CheckboxComponent c = new CheckboxComponent(ch, checked, x,y,w,h);
        m.components.put(ch, c);
        return ch;
    }

    public String addSliderInternal(String menuHandle, double min, double max, double value, boolean vertical, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        SliderComponent c = new SliderComponent(ch, min, max, value, vertical, x,y,w,h);
        m.components.put(ch, c);
        return ch;
    }

    public String addTextBoxInternal(String menuHandle, String text, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        TextBoxComponent c = new TextBoxComponent(ch, text == null ? "" : text, x,y,w,h);
        m.components.put(ch, c);
        return ch;
    }

    public String addProgressInternal(String menuHandle, double progress, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        ProgressComponent c = new ProgressComponent(ch, progress, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addDropdownInternal(String menuHandle, List<?> itemsObj, int selectedIndex, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        List<String> items = new ArrayList<>();
        if (itemsObj != null) for (Object o : itemsObj) items.add(String.valueOf(o));
        DropdownComponent c = new DropdownComponent(ch, items, selectedIndex, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addListBoxInternal(String menuHandle, List<?> itemsObj, int selectedIndex, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        List<String> items = new ArrayList<>();
        if (itemsObj != null) for (Object o : itemsObj) items.add(String.valueOf(o));
        ListBoxComponent c = new ListBoxComponent(ch, items, selectedIndex, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addImageInternal(String menuHandle, Object textureObj, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        Identifier tex = null;
        try {
            if (textureObj instanceof Identifier id) tex = id;
            else if (textureObj instanceof String s) tex = parseIdentifier(s);
        } catch (Throwable ignored) {}
        MenuImageComponent c = new MenuImageComponent(ch, tex, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addIconButtonInternal(String menuHandle, Object textureObj, String text, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        Identifier tex = null;
        try {
            if (textureObj instanceof Identifier id) tex = id;
            else if (textureObj instanceof String s) tex = parseIdentifier(s);
        } catch (Throwable ignored) {}
        IconButtonComponent c = new IconButtonComponent(ch, tex, text == null ? "" : text, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addToggleInternal(String menuHandle, boolean on, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        ToggleComponent c = new ToggleComponent(ch, on, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addSpinnerInternal(String menuHandle, double min, double max, double step, double value, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        SpinnerComponent c = new SpinnerComponent(ch, min, max, step, value, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addColorPickerInternal(String menuHandle, int color, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        ColorPickerComponent c = new ColorPickerComponent(ch, color, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addCanvasInternal(String menuHandle, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        CanvasComponent c = new CanvasComponent(ch, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addTabsInternal(String menuHandle, List<?> tabsObj, int activeIndex, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        List<String> tabs = new ArrayList<>();
        if (tabsObj != null) for (Object o : tabsObj) tabs.add(String.valueOf(o));
        TabsComponent c = new TabsComponent(ch, tabs, activeIndex, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public String addPanelInternal(String menuHandle, double x, double y, double w, double h) {
        Menu m = menus.get(menuHandle);
        if (m == null) return null;
        String ch = newHandle("comp");
        PanelComponent c = new PanelComponent(ch, x, y, w, h);
        m.components.put(ch, c);
        return ch;
    }

    public void setTooltipForComponent(String compHandle, String text) {
        if (compHandle == null) return;
        if (text == null) tooltips.remove(compHandle); else tooltips.put(compHandle, text);
    }

    public Map<String, String> tooltips() { return tooltips; }

    public void openMenu(String menuHandle, double posX, double posY, boolean freeMouse) {
        Menu m = menus.get(menuHandle);
        if (m == null) return;
        m.visible = true;
        m.posX = posX; m.posY = posY;
        if (freeMouse) {
            try {
                net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
                if (mc != null && mc.getWindow() != null) {
                    long wh = mc.getWindow().getHandle();
                    GLFW.glfwSetInputMode(wh, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
                }
            } catch (Throwable ignored) {}
        }
    }

    public void closeMenu(String menuHandle, boolean recaptureMouse) {
        Menu m = menus.get(menuHandle);
        if (m == null) return;
        m.visible = false;
        if (recaptureMouse) {
            try {
                net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
                if (mc != null && mc.getWindow() != null) {
                    long wh = mc.getWindow().getHandle();
                    GLFW.glfwSetInputMode(wh, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED);
                }
            } catch (Throwable ignored) {}
        }
    }

    private void dispatchClickToScripts(String compHandle, Map<String,Object> payload) {
        // Invoke PJBScriptEngine handlers for event "menu_click" with channel == compHandle
        for (RegisteredScript s : scripts.values()) {
            try {
                try { sandboxManager.dispatchEvent(s, "menu_click", payload, compHandle); } catch (Throwable ignored) {}
            } catch (Throwable ignored) {}
        }
    }

    public void enqueueOutbound(Map<String, Object> payload) {
        outboundData.add(payload);
    }

    public boolean networkCustomRecvSubscribed() {
        return networkCustomRecvSubscribed;
    }

    public void setNetworkCustomRecvSubscribed(boolean value) {
        networkCustomRecvSubscribed = value;
    }

    public Map<String, Object> lastIncomingCustomData() {
        return lastIncomingCustomData;
    }

    public void setLastIncomingCustomData(Map<String, Object> data) {
        lastIncomingCustomData = data == null ? Map.of() : Map.copyOf(data);
    }

    public void showPermissionPrompt(int requestId, List<String> capabilities, String reason, boolean rememberDefault,
                                     BiConsumer<Boolean, Boolean> callback) {
        if (capabilities == null) capabilities = List.of();
        // Always register a lightweight, non-modal permission prompt entry.
        // Full-screen GUI prompts were deliberately removed in favor of
        // chat-based packet-driven negotiation.
        PermissionPrompt previous = permissionPrompts.get(requestId);
        PermissionPrompt prompt = new PermissionPrompt(requestId, List.copyOf(capabilities), reason == null ? "" : reason, rememberDefault,
                previous == null ? callback : previous.callback);
        permissionPrompts.put(requestId, prompt);
        if (previous != null && activePermissionPrompt != null && activePermissionPrompt == requestId) {
            showPermissionPromptScreen(requestId);
            return;
        }
        if (activePermissionPrompt == null) {
            showPermissionPromptScreen(requestId);
        } else {
            permissionPromptQueue.add(requestId);
        }
    }

    /**
     * Consume and resolve a pending permission prompt. This removes the
     * prompt, calls its callback (so local state like permission grants and
     * pending scripts are handled), and returns the requested capability list
     * so callers can include it in a PERMISSION_DECISION frame.
     */
    public List<String> consumePermissionPromptForDecision(int requestId, boolean allowed, boolean remember) {
        PermissionPrompt p = permissionPrompts.remove(requestId);
        if (p == null) return List.of();
        try {
            p.callback.accept(allowed, remember);
        } catch (Throwable t) {
            // ignore
        }
        if (activePermissionPrompt != null && activePermissionPrompt == requestId) {
            activePermissionPrompt = null;
            Integer next = permissionPromptQueue.poll();
            if (next != null) showPermissionPromptScreen(next);
        }
        return p.capabilities == null ? List.of() : List.copyOf(p.capabilities);
    }

    private void showPermissionPromptScreen(int requestId) {
        PermissionPrompt prompt = permissionPrompts.get(requestId);
        if (prompt == null) return;
        activePermissionPrompt = requestId;
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc != null) {
            mc.execute(() -> mc.setScreen(new com.pyjavabridge.client.gui.PermissionScreen(
                    requestId, prompt.capabilities, prompt.reason, prompt.remember)));
        }
    }

    public void tick(MinecraftClient client) {
        // Allow processing permission prompts and key polling while the
        // player object may still be null (e.g. during connection). Only
        // bail out if there's no window (no UI available).
        if (client.getWindow() == null) {
            return;
        }

        // Purge stale permission prompts older than 60s so the HUD
        // overlay does not persist indefinitely if the server's flow
        // or the player never responds.
        long now = System.currentTimeMillis();
        permissionPrompts.entrySet().removeIf(ent -> now - ent.getValue().createdAt > 60_000L);

        long windowHandle = client.getWindow().getHandle();
        Set<Integer> watched = ConcurrentHashMap.newKeySet();
        watched.addAll(keydownKeys);
        watched.addAll(keyupKeys);
        // If a textbox is focused, also watch typical typing keys so we
        // can capture characters and simple editing (backspace).
        if (focusedTextBoxHandle != null) {
            for (int k : TYPING_KEYS) watched.add(k);
            watched.add(GLFW.GLFW_KEY_BACKSPACE);
        }

        for (int code : watched) {
            boolean pressed = GLFW.glfwGetKey(windowHandle, code) == GLFW.GLFW_PRESS;
            boolean previous = lastKeyStates.getOrDefault(code, false);

            if (pressed && !previous && keydownKeys.contains(code)) {
                enqueueOutbound(Map.of("event", "keydown", "key_code", code, "key", keyName(code)));
            }
            if (!pressed && previous && keyupKeys.contains(code)) {
                enqueueOutbound(Map.of("event", "keyup", "key_code", code, "key", keyName(code)));
            }

            // Simple text input capture for focused textboxes (basic ASCII)
            if (focusedTextBoxHandle != null && pressed && !previous) {
                boolean shift = GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                        || GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
                if (code == GLFW.GLFW_KEY_BACKSPACE) {
                    for (Menu m2 : menus.values()) {
                        ClientRuntime.Component comp = m2.components().get(focusedTextBoxHandle);
                        if (comp instanceof TextBoxComponent tc) {
                            String t = tc.text == null ? "" : tc.text;
                            if (!t.isEmpty()) tc.text = t.substring(0, Math.max(0, t.length() - 1));
                            break;
                        }
                    }
                } else {
                    char ch = keyCodeToChar(code, shift);
                    if (ch != 0) {
                        for (Menu m2 : menus.values()) {
                            ClientRuntime.Component comp = m2.components().get(focusedTextBoxHandle);
                            if (comp instanceof TextBoxComponent tc) {
                                String t = tc.text == null ? "" : tc.text;
                                tc.text = t + ch;
                                break;
                            }
                        }
                    }
                }
            }

            lastKeyStates.put(code, pressed);
        }

        // Keybind handling requires a player/context; skip it until the
        // player object is available to avoid spurious keybind events.
        if (client.player != null) {
            for (Map.Entry<String, KeyBinding> entry : keybinds.entrySet()) {
                if (!keybindSubscriptions.contains(entry.getKey())) {
                    continue;
                }

                KeyBinding binding = entry.getValue();
                while (binding.wasPressed()) {
                    enqueueOutbound(Map.of("event", "keybind", "bind", entry.getKey()));
                }
            }
        }

        // Handle any active permission prompts via simple key bindings:
        if (!permissionPrompts.isEmpty()) {
            // reuse windowHandle from above
            for (PermissionPrompt prompt : permissionPrompts.values()) {
                boolean yNow = GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_Y) == GLFW.GLFW_PRESS;
                boolean nNow = GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_N) == GLFW.GLFW_PRESS;
                boolean rNow = GLFW.glfwGetKey(windowHandle, GLFW.GLFW_KEY_R) == GLFW.GLFW_PRESS;

                if (yNow && !prompt.lastY) {
                    com.pyjavabridge.client.PjbClientMod.sendPermissionDecision(prompt.requestId, true, prompt.remember);
                    continue;
                }
                if (nNow && !prompt.lastN) {
                    com.pyjavabridge.client.PjbClientMod.sendPermissionDecision(prompt.requestId, false, prompt.remember);
                    continue;
                }
                if (rNow && !prompt.lastR) {
                    // Toggle remember
                    prompt.remember = !prompt.remember;
                }

                prompt.lastY = yNow;
                prompt.lastN = nNow;
                prompt.lastR = rNow;
            }
        }

        // Mouse input & menu interaction handling
        try {
            try (MemoryStack ms = MemoryStack.stackPush()) {
                DoubleBuffer xb = ms.mallocDouble(1);
                DoubleBuffer yb = ms.mallocDouble(1);
                GLFW.glfwGetCursorPos(windowHandle, xb, yb);
                double mx = xb.get(0);
                double my = yb.get(0);
                int winW = client.getWindow().getWidth();
                int winH = client.getWindow().getHeight();
                int scaledW = client.getWindow().getScaledWidth();
                int scaledH = client.getWindow().getScaledHeight();
                double scale = winW == 0 ? 1.0 : ((double) scaledW) / (double) winW;
                double sx = mx * scale;
                double sy = my * scale;
                lastMouseX = sx; lastMouseY = sy;

                boolean leftNow = GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_1) == GLFW.GLFW_PRESS;

                // locate topmost component under cursor
                ClientRuntime.Menu hoverMenuObj = null;
                ClientRuntime.Component hoverComp = null;
                int bestZ = Integer.MIN_VALUE;
                for (Menu m : menus.values()) {
                    if (!m.visible) continue;
                    int menuX = (int) Math.round((Math.abs(m.posX) <= 1.0 ? m.posX * scaledW : m.posX));
                    int menuY = (int) Math.round((Math.abs(m.posY) <= 1.0 ? m.posY * scaledH : m.posY));
                    int menuW = (int) Math.round((Math.abs(m.widthNorm) <= 1.0 ? m.widthNorm * scaledW : m.widthNorm));
                    int menuH = (int) Math.round((Math.abs(m.heightNorm) <= 1.0 ? m.heightNorm * scaledH : m.heightNorm));
                    for (ClientRuntime.Component c : m.components().values()) {
                        int cx = menuX + (int) Math.round((Math.abs(c.x) <= 1.0 ? c.x * menuW : c.x));
                        int cy = menuY + (int) Math.round((Math.abs(c.y) <= 1.0 ? c.y * menuH : c.y));
                        int cw = (int) Math.round((Math.abs(c.w) <= 1.0 ? c.w * menuW : c.w));
                        int ch = (int) Math.round((Math.abs(c.h) <= 1.0 ? c.h * menuH : c.h));
                        int chEnd = ch;
                        if (c instanceof DropdownComponent dc && dc.open) {
                            int extra = Math.min(dc.items.size(), 8) * ch; // limit expansion
                            chEnd = ch + extra;
                        }
                        if (sx >= cx && sx <= cx + cw && sy >= cy && sy <= cy + chEnd) {
                            if (m.zIndex >= bestZ) { hoverMenuObj = m; hoverComp = c; bestZ = m.zIndex; }
                        }
                    }
                }

                if (leftNow && !lastLeftMouseDown) {
                    if (hoverComp != null) {
                        pressedComponentHandle = hoverComp.handle;
                        if (hoverComp instanceof SliderComponent) draggingComponentHandle = hoverComp.handle;
                        if (hoverComp instanceof TextBoxComponent) {
                            focusedTextBoxHandle = hoverComp.handle;
                            ((TextBoxComponent) hoverComp).focused = true;
                        }
                        if (hoverComp instanceof CanvasComponent cc) {
                            draggingComponentHandle = hoverComp.handle;
                            // start a new stroke (normalized coordinates)
                            try {
                                cc.strokes.add(new ArrayList<>());
                                // add initial point normalized within component
                                for (Menu mm : menus.values()) {
                                    if (!mm.visible) continue;
                                    if (mm.components().containsKey(cc.handle)) {
                                        int menuX = (int) Math.round((Math.abs(mm.posX) <= 1.0 ? mm.posX * scaledW : mm.posX));
                                        int menuY = (int) Math.round((Math.abs(mm.posY) <= 1.0 ? mm.posY * scaledH : mm.posY));
                                        int menuW = (int) Math.round((Math.abs(mm.widthNorm) <= 1.0 ? mm.widthNorm * scaledW : mm.widthNorm));
                                        int menuH = (int) Math.round((Math.abs(mm.heightNorm) <= 1.0 ? mm.heightNorm * scaledH : mm.heightNorm));
                                        int cx = menuX + (int) Math.round((Math.abs(cc.x) <= 1.0 ? cc.x * menuW : cc.x));
                                        int cy = menuY + (int) Math.round((Math.abs(cc.y) <= 1.0 ? cc.y * menuH : cc.y));
                                        int cw = (int) Math.round((Math.abs(cc.w) <= 1.0 ? cc.w * menuW : cc.w));
                                        int ch = (int) Math.round((Math.abs(cc.h) <= 1.0 ? cc.h * menuH : cc.h));
                                        double nx = Math.max(0.0, Math.min(1.0, (sx - cx) / (double) Math.max(1, cw)));
                                        double ny = Math.max(0.0, Math.min(1.0, (sy - cy) / (double) Math.max(1, ch)));
                                        cc.strokes.get(cc.strokes.size() - 1).add(new double[]{nx, ny});
                                        break;
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                        if (hoverComp instanceof DropdownComponent dc) {
                            // compute component bounds and toggle/select
                            try {
                                Menu mm = hoverMenuObj;
                                int menuX = (int) Math.round((Math.abs(mm.posX) <= 1.0 ? mm.posX * scaledW : mm.posX));
                                int menuY = (int) Math.round((Math.abs(mm.posY) <= 1.0 ? mm.posY * scaledH : mm.posY));
                                int menuW = (int) Math.round((Math.abs(mm.widthNorm) <= 1.0 ? mm.widthNorm * scaledW : mm.widthNorm));
                                int menuH = (int) Math.round((Math.abs(mm.heightNorm) <= 1.0 ? mm.heightNorm * scaledH : mm.heightNorm));
                                int cx = menuX + (int) Math.round((Math.abs(dc.x) <= 1.0 ? dc.x * menuW : dc.x));
                                int cy = menuY + (int) Math.round((Math.abs(dc.y) <= 1.0 ? dc.y * menuH : dc.y));
                                int cw = (int) Math.round((Math.abs(dc.w) <= 1.0 ? dc.w * menuW : dc.w));
                                int ch = (int) Math.round((Math.abs(dc.h) <= 1.0 ? dc.h * menuH : dc.h));
                                double localY = sy - cy;
                                if (localY >= 0 && localY <= ch) {
                                    dc.open = !dc.open;
                                } else if (dc.open && localY > ch) {
                                    int idx = (int) Math.floor((localY - ch) / (double) Math.max(1, ch));
                                    if (idx >= 0 && idx < dc.items.size()) {
                                        dc.selectedIndex = idx;
                                        dc.open = false;
                                        Map<String, Object> p2 = new LinkedHashMap<>();
                                        p2.put("type", "dropdown_select");
                                        p2.put("index", idx);
                                        p2.put("value", dc.items.get(idx));
                                        dispatchClickToScripts(dc.handle, p2);
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                        Map<String,Object> payload = new LinkedHashMap<>();
                        payload.put("type", "mousedown");
                        payload.put("x", sx); payload.put("y", sy);
                        payload.put("menu", hoverMenuObj.handle());
                        payload.put("comp", hoverComp.handle);
                        dispatchClickToScripts(hoverComp.handle, payload);
                    } else {
                        pressedComponentHandle = null;
                    }
                }

                if (!leftNow && lastLeftMouseDown) {
                    if (pressedComponentHandle != null && hoverComp != null && pressedComponentHandle.equals(hoverComp.handle)) {
                        Map<String,Object> payload = new LinkedHashMap<>();
                        payload.put("type", "click");
                        payload.put("x", sx); payload.put("y", sy);
                        payload.put("menu", hoverMenuObj.handle());
                        payload.put("comp", hoverComp.handle);
                        dispatchClickToScripts(hoverComp.handle, payload);

                        if (hoverComp instanceof CheckboxComponent cb) {
                            cb.checked = !cb.checked;
                            Map<String,Object> p2 = new LinkedHashMap<>();
                            p2.put("type", "toggle");
                            p2.put("checked", cb.checked);
                            dispatchClickToScripts(cb.handle, p2);
                        } else if (hoverComp instanceof SliderComponent sc) {
                            int menuX = (int) Math.round((Math.abs(hoverMenuObj.posX) <= 1.0 ? hoverMenuObj.posX * scaledW : hoverMenuObj.posX));
                            int menuW = (int) Math.round((Math.abs(hoverMenuObj.widthNorm) <= 1.0 ? hoverMenuObj.widthNorm * scaledW : hoverMenuObj.widthNorm));
                            int cx = menuX + (int) Math.round((Math.abs(sc.x) <= 1.0 ? sc.x * menuW : sc.x));
                            int cw = (int) Math.round((Math.abs(sc.w) <= 1.0 ? sc.w * menuW : sc.w));
                            double local = (sx - cx) / (double) Math.max(1, cw);
                            local = Math.max(0.0, Math.min(1.0, local));
                            sc.value = sc.min + local * (sc.max - sc.min);
                            Map<String,Object> p2 = new LinkedHashMap<>();
                            p2.put("type", "slider_change");
                            p2.put("value", sc.value);
                            dispatchClickToScripts(sc.handle, p2);
                        } else if (hoverComp instanceof SpinnerComponent sp) {
                            try {
                                int menuX = (int) Math.round((Math.abs(hoverMenuObj.posX) <= 1.0 ? hoverMenuObj.posX * scaledW : hoverMenuObj.posX));
                                int menuW = (int) Math.round((Math.abs(hoverMenuObj.widthNorm) <= 1.0 ? hoverMenuObj.widthNorm * scaledW : hoverMenuObj.widthNorm));
                                int cx = menuX + (int) Math.round((Math.abs(sp.x) <= 1.0 ? sp.x * menuW : sp.x));
                                int cw = (int) Math.round((Math.abs(sp.w) <= 1.0 ? sp.w * menuW : sp.w));
                                double localX = sx - cx;
                                if (localX > cw - 20) {
                                    sp.value = Math.min(sp.max, sp.value + sp.step);
                                } else if (localX < 20) {
                                    sp.value = Math.max(sp.min, sp.value - sp.step);
                                }
                                Map<String,Object> p3 = new LinkedHashMap<>(); p3.put("type", "spinner_change"); p3.put("value", sp.value);
                                dispatchClickToScripts(sp.handle, p3);
                            } catch (Throwable ignored) {}
                        } else if (hoverComp instanceof ListBoxComponent lb) {
                            try {
                                int menuX = (int) Math.round((Math.abs(hoverMenuObj.posX) <= 1.0 ? hoverMenuObj.posX * scaledW : hoverMenuObj.posX));
                                int menuW = (int) Math.round((Math.abs(hoverMenuObj.widthNorm) <= 1.0 ? hoverMenuObj.widthNorm * scaledW : hoverMenuObj.widthNorm));
                                int cx = menuX + (int) Math.round((Math.abs(lb.x) <= 1.0 ? lb.x * menuW : lb.x));
                                int cw = (int) Math.round((Math.abs(lb.w) <= 1.0 ? lb.w * menuW : lb.w));
                                int menuY = (int) Math.round((Math.abs(hoverMenuObj.posY) <= 1.0 ? hoverMenuObj.posY * scaledH : hoverMenuObj.posY));
                                int menuH = (int) Math.round((Math.abs(hoverMenuObj.heightNorm) <= 1.0 ? hoverMenuObj.heightNorm * scaledH : hoverMenuObj.heightNorm));
                                int cy = menuY + (int) Math.round((Math.abs(lb.y) <= 1.0 ? lb.y * menuH : lb.y));
                                int ch = (int) Math.round((Math.abs(lb.h) <= 1.0 ? lb.h * menuH : lb.h));
                                double t = (sy - cy) / (double) Math.max(1, ch);
                                int idx = (int) Math.floor(Math.max(0.0, Math.min(0.9999, t)) * Math.max(1, lb.items.size()));
                                if (idx >= 0 && idx < lb.items.size()) {
                                    lb.selectedIndex = idx;
                                    Map<String,Object> p3 = new LinkedHashMap<>(); p3.put("type", "listbox_select"); p3.put("index", idx); p3.put("value", lb.items.get(idx));
                                    dispatchClickToScripts(lb.handle, p3);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                    String endedDrag = draggingComponentHandle;
                    pressedComponentHandle = null;
                    draggingComponentHandle = null;
                    if (endedDrag != null) {
                        try {
                            for (Menu mm : menus.values()) {
                                ClientRuntime.Component cc = mm.components().get(endedDrag);
                                if (cc instanceof CanvasComponent canvas) {
                                    Map<String,Object> p = new LinkedHashMap<>(); p.put("type", "canvas_end"); p.put("strokes", canvas.strokes);
                                    dispatchClickToScripts(canvas.handle, p);
                                    break;
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }

                // dragging updates
                if (draggingComponentHandle != null) {
                    for (Menu m : menus.values()) {
                        ClientRuntime.Component c = m.components().get(draggingComponentHandle);
                        if (c != null && c instanceof SliderComponent sc) {
                            int menuX = (int) Math.round((Math.abs(m.posX) <= 1.0 ? m.posX * scaledW : m.posX));
                            int menuW = (int) Math.round((Math.abs(m.widthNorm) <= 1.0 ? m.widthNorm * scaledW : m.widthNorm));
                            int cx = menuX + (int) Math.round((Math.abs(sc.x) <= 1.0 ? sc.x * menuW : sc.x));
                            int cw = (int) Math.round((Math.abs(sc.w) <= 1.0 ? sc.w * menuW : sc.w));
                            double local = (sx - cx) / (double) Math.max(1, cw);
                            local = Math.max(0.0, Math.min(1.0, local));
                            sc.value = sc.min + local * (sc.max - sc.min);
                            Map<String,Object> p2 = new LinkedHashMap<>(); p2.put("type", "slider_drag"); p2.put("value", sc.value);
                            dispatchClickToScripts(sc.handle, p2);
                            break;
                        }
                        if (c != null && c instanceof CanvasComponent cc) {
                            try {
                                int menuX = (int) Math.round((Math.abs(m.posX) <= 1.0 ? m.posX * scaledW : m.posX));
                                int menuY = (int) Math.round((Math.abs(m.posY) <= 1.0 ? m.posY * scaledH : m.posY));
                                int menuW = (int) Math.round((Math.abs(m.widthNorm) <= 1.0 ? m.widthNorm * scaledW : m.widthNorm));
                                int menuH = (int) Math.round((Math.abs(m.heightNorm) <= 1.0 ? m.heightNorm * scaledH : m.heightNorm));
                                int cx = menuX + (int) Math.round((Math.abs(cc.x) <= 1.0 ? cc.x * menuW : cc.x));
                                int cy = menuY + (int) Math.round((Math.abs(cc.y) <= 1.0 ? cc.y * menuH : cc.y));
                                int cw = (int) Math.round((Math.abs(cc.w) <= 1.0 ? cc.w * menuW : cc.w));
                                int ch = (int) Math.round((Math.abs(cc.h) <= 1.0 ? cc.h * menuH : cc.h));
                                if (!cc.strokes.isEmpty()) {
                                    List<double[]> stroke = cc.strokes.get(cc.strokes.size() - 1);
                                    double nx = Math.max(0.0, Math.min(1.0, (sx - cx) / (double) Math.max(1, cw)));
                                    double ny = Math.max(0.0, Math.min(1.0, (sy - cy) / (double) Math.max(1, ch)));
                                    stroke.add(new double[]{nx, ny});
                                    Map<String,Object> p2 = new LinkedHashMap<>(); p2.put("type", "canvas_draw"); p2.put("stroke", stroke);
                                    dispatchClickToScripts(cc.handle, p2);
                                }
                            } catch (Throwable ignored) {}
                            break;
                        }
                    }
                }

                lastLeftMouseDown = leftNow;
            }
        } catch (Throwable ignored) {}

        // Execute scripts only when a player exists (don't run scripts
        // during connection screens). This keeps scripts from interacting
        // with the world until the client is fully in-game.
        if (client.player != null && !scripts.isEmpty()) {
            for (RegisteredScript script : scripts.values()) {
                if (!script.running()) continue;
                // AST-based event dispatch: engine will no-op if event not present
                // This previously dispatched the "frame" event on each tick;
                // rename to "tick" so scripts can opt into per-tick behavior.
                    if (sandboxManager != null) {
                    try { sandboxManager.dispatchEvent(script, "tick", new java.util.LinkedHashMap<>(), null); } catch (Throwable ignored) {}
                } else {
                    try { sandboxManager.dispatchEvent(script, "tick", new java.util.LinkedHashMap<>(), null); } catch (Throwable ignored) {}
                }
            }
        }
    }

    public List<Map<String, Object>> drainOutboundData(int maxEntries) {
        if (maxEntries <= 0) {
            return List.of();
        }

        List<Map<String, Object>> drained = new ArrayList<>();
        for (int i = 0; i < maxEntries; i++) {
            Map<String, Object> item = outboundData.poll();
            if (item == null) {
                break;
            }
            drained.add(item);
        }
        return drained;
    }

    public void renderHud(DrawContext drawContext, RenderTickCounter tickDelta) {
        // Prevent re-entrant calls to renderHud which may happen when
        // script code mutates the HUD during rendering (for example,
        // calling chat.addMessage()). If a nested call is detected,
        // skip the inner invocation to avoid infinite recursion.
        if (!inHudRender.compareAndSet(false, true)) {
            return;
        }
        int width = drawContext.getScaledWindowWidth();
        int height = drawContext.getScaledWindowHeight();

        // Log when text2d component count changes (instrumentation for testing)
        int _text2d_count = text2dComponents.size();
        if (_text2d_count != lastText2dCount) {
            PjbClientMod.LOGGER.debug("ClientRuntime: text2dComponents size={}", _text2d_count);
            lastText2dCount = _text2d_count;
        }

        // Dispatch per-frame (render) event to scripts. Scripts that want
        // to run once per render frame should register for the "frame"
        // event; scripts that want per-tick behavior should register for
        // "tick" (dispatched from ClientTickEvents).
        try {
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            if (mc != null && mc.player != null && !scripts.isEmpty()) {
                for (RegisteredScript script : scripts.values()) {
                    if (!script.running()) continue;
                    if (sandboxManager != null) {
                    try { sandboxManager.dispatchEvent(script, "frame", new java.util.LinkedHashMap<>(), null); } catch (Throwable ignored) {}
                } else {
                    try { sandboxManager.dispatchEvent(script, "frame", new java.util.LinkedHashMap<>(), null); } catch (Throwable ignored) {}
                }
                }
            }
        } catch (Throwable ignored) {}

        // Delegate remaining scene rendering to capabilities.runtime.Renderer
        try {
            capabilities.runtime.Renderer.renderScene(this, drawContext, tickDelta);
        } finally {
            inHudRender.set(false);
        }
    }

    public Identifier ensureTexture(String handle, Object imageObj) throws IOException {
        return TextureHelper.ensureTexture(this, handle, imageObj);
    }

    public void destroyTexture(String handle) {
        TextureHelper.destroyTexture(this, handle);
    }

    public static Map<String, Object> ok(Map<String, Object> result) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", "ok");
        payload.put("result", result);
        return payload;
    }

    public static Map<String, Object> fail(String message, String code) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", "fail");
        payload.put("message", message);
        payload.put("code", code);
        return payload;
    }

    public static int parseKeyCode(String key) {
        if (key == null || key.isBlank()) {
            return -1;
        }

        String normalized = key.trim().toUpperCase();
        if (normalized.length() == 1) {
            char c = normalized.charAt(0);
            if (c >= 'A' && c <= 'Z') {
                return GLFW.GLFW_KEY_A + (c - 'A');
            }
            if (c >= '0' && c <= '9') {
                return GLFW.GLFW_KEY_0 + (c - '0');
            }
        }

        try {
            return Integer.parseInt(normalized);
        } catch (NumberFormatException ignored) {
        }

        String fieldName = normalized.startsWith("GLFW_KEY_") ? normalized : "GLFW_KEY_" + normalized;
        try {
            return GLFW.class.getField(fieldName).getInt(null);
        } catch (Exception ignored) {
            return -1;
        }
    }

    public static String keyName(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) ('A' + (keyCode - GLFW.GLFW_KEY_A)));
        }
        if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) ('0' + (keyCode - GLFW.GLFW_KEY_0)));
        }
        return "KEY_" + keyCode;
    }

    private static char keyCodeToChar(int code, boolean shift) {
        if (code >= GLFW.GLFW_KEY_A && code <= GLFW.GLFW_KEY_Z) {
            char base = shift ? 'A' : 'a';
            return (char) (base + (code - GLFW.GLFW_KEY_A));
        }
        if (code >= GLFW.GLFW_KEY_0 && code <= GLFW.GLFW_KEY_9) {
            return (char) ('0' + (code - GLFW.GLFW_KEY_0));
        }
        return switch (code) {
            case GLFW.GLFW_KEY_SPACE -> ' ';
            case GLFW.GLFW_KEY_PERIOD -> '.';
            case GLFW.GLFW_KEY_COMMA -> ',';
            case GLFW.GLFW_KEY_MINUS -> (shift ? '_' : '-');
            case GLFW.GLFW_KEY_EQUAL -> (shift ? '+' : '=');
            case GLFW.GLFW_KEY_SLASH -> '/';
            case GLFW.GLFW_KEY_SEMICOLON -> ';';
            case GLFW.GLFW_KEY_APOSTROPHE -> '\'';
            case GLFW.GLFW_KEY_LEFT_BRACKET -> '[';
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> ']';
            case GLFW.GLFW_KEY_BACKSLASH -> '\\';
            default -> 0;
        };
    }

    @Nullable
    public static Identifier parseIdentifier(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.contains(":") ? value : "minecraft:" + value;
        try {
            return Identifier.of(normalized);
        } catch (Exception ignored) {
            return null;
        }
    }

    private record ScreenPoint(int x, int y) {
    }

    private static final class PermissionPrompt {
        final int requestId;
        final List<String> capabilities;
        final String reason;
        final long createdAt;
        volatile boolean remember;
        volatile boolean lastY = false;
        volatile boolean lastN = false;
        volatile boolean lastR = false;
        final BiConsumer<Boolean, Boolean> callback;

        PermissionPrompt(int requestId, List<String> capabilities, String reason, boolean remember, BiConsumer<Boolean, Boolean> callback) {
            this.requestId = requestId;
            this.capabilities = capabilities;
            this.reason = reason;
            this.remember = remember;
            this.createdAt = System.currentTimeMillis();
            this.callback = callback;
        }
    }

    public record Line2D(double x1, double y1, double x2, double y2, double width, int color) {
    }

    public record Rect2D(double x1, double y1, double x2, double y2, double width, double cornerRadius, int color) {
    }

    public record Circle2D(double x, double y, double radius, int color) {
    }

    public record Line3D(double x1, double y1, double z1, double x2, double y2, double z2, double width, int color) {
    }

    public record Rect3D(double x1, double y1, double z1, double x2, double y2, double z2, double width,
                          double cornerRadius, int color) {
    }

    public record Ball3D(double x, double y, double z, double radius, int color) {
    }

    public record TextComponent2D(String text, double x, double y, double fontSize, int color) {
    }

    public record ImageComponent2D(Identifier texture, double x, double y, double width, double height) {
    }

    public record TextComponent3D(String text, double x, double y, double z, double fontSize, double yaw,
                                   double pitch, int color) {
    }

    public record ImageComponent3D(Identifier texture, double x, double y, double z, double width, double height,
                                    double yaw, double pitch) {
    }

    public static final class RegisteredScript {
        private final String name;
        private final String source;
        private final Map<String, Object> metadata;
        private volatile boolean running;
        private final Map<String, Object> runtimeState = new ConcurrentHashMap<>();

        public RegisteredScript(String name, String source, Map<String, Object> metadata, boolean running) {
            this.name = name;
            this.source = source;
            this.metadata = metadata;
            this.running = running;
        }

        public String name() {
            return name;
        }

        public String source() {
            return source;
        }

        public Map<String, Object> metadata() {
            return metadata;
        }

        public Map<String, Object> runtimeState() {
            return runtimeState;
        }

        public boolean running() {
            return running;
        }

        public void setRunning(boolean value) {
            running = value;
        }
    }
}
