package com.pyjavabridge.client.gui;

import com.pyjavabridge.client.PjbClientMod;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Objects;

/** Resource-pack-style consent screen for client capabilities. */
public final class PermissionScreen extends Screen {
    private final int requestId;
    private final List<String> capabilities;
    private final String reason;
    private boolean remember;

    public PermissionScreen(int requestId, List<String> capabilities, String reason, boolean remember) {
        super(Text.literal(Objects.toString(capabilities, "").contains("script.run")
                ? "Allow this server to run scripts?" : "Client Mod Permissions"));
        this.requestId = requestId;
        this.capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
        this.reason = reason == null ? "" : reason;
        this.remember = remember;
    }

    private String buildMessage() {
        boolean scripts = capabilities != null && capabilities.contains("script.run");
        StringBuilder text = new StringBuilder(scripts
                ? "This server wants to run client scripts on this Minecraft client.\nScripts run in a sandbox and only receive the permissions below."
                : "This server requests the following client permissions:");
        if (reason != null && !reason.isBlank()) text.append("\n\n").append(reason);
        text.append(scripts ? "\n\nRequested capabilities:" : "");
        if (capabilities != null && !capabilities.isEmpty()) {
            for (String capability : capabilities) text.append("\n- ").append(capability);
        } else {
            text.append("\n- (none)");
        }
        return text.toString();
    }

    @Override
    protected void init() {
        int center = this.width / 2;
        int y = this.height / 2 + 25;
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Accept"), button -> decide(true))
                .dimensions(center - 155, y, 100, 20).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Deny"), button -> decide(false))
                .dimensions(center - 50, y, 100, 20).build());
        this.addDrawableChild(ButtonWidget.builder(rememberLabel(), button -> {
            remember = !remember;
            button.setMessage(rememberLabel());
        }).dimensions(center + 55, y, 100, 20).build());
    }

    private Text rememberLabel() {
        return Text.literal(remember ? "Remember: ON" : "Remember: OFF");
    }

    private void decide(boolean allowed) {
        if (allowed && remember) {
            PjbClientMod.rememberPermissions(capabilities);
        }
        PjbClientMod.sendPermissionDecision(requestId, allowed, remember);
        this.close();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        // Guard against missing textRenderer (can happen during early init)
        if (this.textRenderer == null) return;
        int center = this.width / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, center, 35, 0xFFFFFF);
        int y = 60;
        String message = buildMessage();
        if (message == null || message.isBlank()) {
            message = "No permission details available.";
        }
        for (String line : message.split("\\n", -1)) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(line), center, y, 0xD0D0D0);
            y += 12;
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
