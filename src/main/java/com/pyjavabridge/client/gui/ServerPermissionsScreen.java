package com.pyjavabridge.client.gui;

import com.pyjavabridge.client.ClientPermissionStore;
import com.pyjavabridge.client.ClientServerSettings;
import com.pyjavabridge.client.net.ClientTcpTransport;
import com.pyjavabridge.client.net.ServerStatusCache;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Per-server permissions and client-mod enable/disable UI. */
public final class ServerPermissionsScreen extends Screen {
    private final Screen parent;
    private final ServerInfo server;
    private final String serverKey;
    private final List<String> capabilities;

    public ServerPermissionsScreen(Screen parent, ServerInfo server) {
        super(Text.literal("Client Mod Permissions"));
        this.parent = parent;
        this.server = server;
        this.serverKey = ServerStatusCache.key(
                ClientTcpTransport.hostOf(server.address), ClientTcpTransport.portOf(server.address));
        this.capabilities = new ArrayList<>(ClientPermissionStore.get(serverKey));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 155;
        int y = 50;
        for (String capability : capabilities) {
            this.addDrawableChild(ButtonWidget.builder(Text.literal("Remove " + capability), button -> {
                ClientPermissionStore.forget(serverKey, List.of(capability));
                this.client.setScreen(new ServerPermissionsScreen(parent, currentServer()));
            }).dimensions(left, y, 200, 20).build());
            y += 24;
            if (y > this.height - 60) break;
        }
        boolean disabled = ClientServerSettings.isDisabled(serverKey);
        this.addDrawableChild(ButtonWidget.builder(
                Text.literal(disabled ? "Enable client mod" : "Disable client mod"),
                button -> {
                    ClientServerSettings.setDisabled(serverKey, !disabled);
                    ServerStatusCache.invalidate(serverKey);
                    this.client.setScreen(new ServerPermissionsScreen(parent, currentServer()));
                }).dimensions(left, this.height - 55, 200, 20).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Back"), button -> this.close())
                .dimensions(this.width / 2 - 60, this.height - 30, 120, 20).build());
    }

    private ServerInfo currentServer() {
        return server;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 20, 0xFFFFFF);
        int y = 35;
        if (capabilities.isEmpty()) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("No granted permissions."),
                    this.width / 2, y, 0xA0A0A0);
        }
    }

    @Override
    public void close() {
        this.client.setScreen(parent);
    }
}
