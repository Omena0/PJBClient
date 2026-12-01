package capabilities.runtime;

import com.pyjavabridge.client.runtime.ClientRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

public final class Renderer {
    private Renderer() {}

    public static void renderScene(ClientRuntime runtime, DrawContext drawContext, RenderTickCounter tickDelta) {
        int width = drawContext.getScaledWindowWidth();
        int height = drawContext.getScaledWindowHeight();

        // 2D primitives
        for (ClientRuntime.Line2D line : runtime.draw2dLines().values()) {
            drawLine(drawContext,
                    toScreenX(line.x1(), width), toScreenY(line.y1(), height),
                    toScreenX(line.x2(), width), toScreenY(line.y2(), height),
                    line.width(), line.color());
        }

        for (ClientRuntime.Rect2D rect : runtime.draw2dRects().values()) {
            drawRect(drawContext, width, height, rect);
        }

        for (ClientRuntime.Circle2D circle : runtime.draw2dCircles().values()) {
            drawCircle(drawContext, toScreenX(circle.x(), width), toScreenY(circle.y(), height),
                    (int) Math.round(normalizedLength(circle.radius(), Math.min(width, height))), circle.color());
        }

        // 2D text components
        TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
        for (ClientRuntime.TextComponent2D text : runtime.text2dComponents().values()) {
            int x = toScreenX(text.x(), width);
            int y = toScreenY(text.y(), height);
            float scale = (float) (text.fontSize() / 9.0);
            drawContext.getMatrices().pushMatrix();
            drawContext.getMatrices().translate((float) x, (float) y);
            drawContext.getMatrices().scale(scale, scale);
            // Render text using DrawContext with shadow flag for broad mapping compatibility
            drawContext.drawText(textRenderer, text.text(), 0, 0, text.color(), true);
            drawContext.getMatrices().popMatrix();
        }

        // 2D images
        for (ClientRuntime.ImageComponent2D image : runtime.image2dComponents().values()) {
            int x = toScreenX(image.x(), width);
            int y = toScreenY(image.y(), height);
            int w = (int) Math.round(normalizedLength(image.width(), width));
            int h = (int) Math.round(normalizedLength(image.height(), height));
            drawContext.drawTexture(RenderPipelines.GUI_TEXTURED, image.texture(), x, y, 0.0f, 0.0f, w, h, w, h);
        }

        // 3D projected primitives
        renderProjected3D(runtime, drawContext, width, height);
    }

    private static void renderProjected3D(ClientRuntime runtime, DrawContext drawContext, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.gameRenderer == null) {
            return;
        }

        for (ClientRuntime.Line3D line : runtime.draw3dLines().values()) {
            ScreenPoint p1 = worldToScreen(line.x1(), line.y1(), line.z1(), width, height);
            ScreenPoint p2 = worldToScreen(line.x2(), line.y2(), line.z2(), width, height);
            if (p1 != null && p2 != null) {
                drawLine(drawContext, p1.x, p1.y, p2.x, p2.y, line.width(), line.color());
            }
        }

        for (ClientRuntime.Rect3D rect : runtime.draw3dRects().values()) {
            java.util.List<ScreenPoint> points = projectBox(rect, width, height);
            if (points.size() != 8) continue;
            int[][] edges = {
                    {0, 1}, {1, 2}, {2, 3}, {3, 0},
                    {4, 5}, {5, 6}, {6, 7}, {7, 4},
                    {0, 4}, {1, 5}, {2, 6}, {3, 7}
            };
            for (int[] edge : edges) {
                ScreenPoint a = points.get(edge[0]);
                ScreenPoint b = points.get(edge[1]);
                drawLine(drawContext, a.x, a.y, b.x, b.y, rect.width(), rect.color());
            }
        }

        for (ClientRuntime.Ball3D ball : runtime.draw3dBalls().values()) {
            ScreenPoint center = worldToScreen(ball.x(), ball.y(), ball.z(), width, height);
            ScreenPoint edge = worldToScreen(ball.x() + ball.radius(), ball.y(), ball.z(), width, height);
            if (center == null || edge == null) continue;
            double hyp = Math.hypot(edge.x - center.x, edge.y - center.y);
            if (!Double.isFinite(hyp)) continue;
            int radius = Math.max(1, (int) Math.round(hyp));
            radius = Math.min(radius, Math.max(width, height));
            drawCircle(drawContext, center.x, center.y, radius, ball.color());
        }

        TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
        for (ClientRuntime.TextComponent3D text : runtime.text3dComponents().values()) {
            ScreenPoint point = worldToScreen(text.x(), text.y(), text.z(), width, height);
            if (point == null) continue;
            float scale = (float) (text.fontSize() / 9.0);
            drawContext.getMatrices().pushMatrix();
            drawContext.getMatrices().translate((float) point.x, (float) point.y);
            drawContext.getMatrices().scale(scale, scale);
            drawContext.drawText(textRenderer, text.text(), 0, 0, text.color(), true);
            drawContext.getMatrices().popMatrix();
        }

        for (ClientRuntime.ImageComponent3D image : runtime.image3dComponents().values()) {
            ScreenPoint point = worldToScreen(image.x(), image.y(), image.z(), width, height);
            if (point == null) continue;
            int w = (int) Math.round(normalizedLength(image.width(), width));
            int h = (int) Math.round(normalizedLength(image.height(), height));
            drawContext.drawTexture(RenderPipelines.GUI_TEXTURED, image.texture(), point.x, point.y, 0.0f, 0.0f, w, h, w, h);
        }
        // Render UI menus on top
        renderMenus(runtime, drawContext, width, height);
    }

    private static void renderMenus(ClientRuntime runtime, DrawContext drawContext, int width, int height) {
        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc == null) return;
        TextRenderer tr = mc.textRenderer;

        for (ClientRuntime.Menu m : runtime.menus().values()) {
            if (!m.visible()) continue;
            int menuX = (int) Math.round(normalizedLength(m.posX(), width));
            int menuY = (int) Math.round(normalizedLength(m.posY(), height));
            int menuW = (int) Math.round(normalizedLength(m.widthNorm(), width));
            int menuH = (int) Math.round(normalizedLength(m.heightNorm(), height));

            // Background
            int bg = 0xCC202020;
            int border = 0xFF606060;
            drawContext.fill(menuX, menuY, menuX + menuW, menuY + menuH, bg);
            // Border
            drawContext.fill(menuX, menuY, menuX + menuW, menuY + 2, border);
            drawContext.fill(menuX, menuY + menuH - 2, menuX + menuW, menuY + menuH, border);
            drawContext.fill(menuX, menuY, menuX + 2, menuY + menuH, border);
            drawContext.fill(menuX + menuW - 2, menuY, menuX + menuW, menuY + menuH, border);

            // Title
            if (m.title() != null && !m.title().isEmpty()) {
                drawContext.drawText(tr, m.title(), menuX + 6, menuY + 4, 0xFFFFFF, false);
            }

            // Components
            for (ClientRuntime.Component c : m.components().values()) {
                int cx = menuX + (int) Math.round(normalizedLength(c.x, menuW));
                int cy = menuY + (int) Math.round(normalizedLength(c.y, menuH));
                int cw = (int) Math.round(normalizedLength(c.w, menuW));
                int ch = (int) Math.round(normalizedLength(c.h, menuH));
                if (c instanceof ClientRuntime.ButtonComponent bc) {
                    int bbg = 0xFF2A2A2A;
                    int bborder = 0xFF505050;
                    drawContext.fill(cx, cy, cx + cw, cy + ch, bbg);
                    drawContext.fill(cx, cy, cx + cw, cy + 2, bborder);
                    drawContext.fill(cx, cy + ch - 2, cx + cw, cy + ch, bborder);
                    int tx = cx + Math.max(4, (cw - tr.getWidth(bc.text))/2);
                    int ty = cy + Math.max(2, (ch - tr.fontHeight)/2);
                    drawContext.drawText(tr, bc.text, tx, ty, 0xFFFFFF, false);
                } else if (c instanceof ClientRuntime.LabelComponent lc) {
                    drawContext.drawText(tr, lc.text, cx, cy, 0xFFFFFF, false);
                } else if (c instanceof ClientRuntime.CheckboxComponent cc) {
                    int size = Math.max(8, Math.min(ch, cw));
                    drawContext.fill(cx, cy, cx + size, cy + size, 0xFF444444);
                    if (cc.checked) drawContext.fill(cx + 2, cy + 2, cx + size - 2, cy + size - 2, 0xFFAAFFAA);
                } else if (c instanceof ClientRuntime.SliderComponent sc) {
                    int trackH = Math.max(4, ch/3);
                    int trackY = cy + (ch - trackH)/2;
                    drawContext.fill(cx, trackY, cx + cw, trackY + trackH, 0xFF333333);
                    double t = (sc.value - sc.min) / (sc.max - sc.min);
                    int knobX = cx + (int) Math.round(t * cw) - 4;
                    drawContext.fill(knobX, trackY - 3, knobX + 8, trackY + trackH + 3, 0xFF888888);
                } else if (c instanceof ClientRuntime.DropdownComponent dc) {
                    int bbg = 0xFF2A2A2A;
                    int bborder = 0xFF505050;
                    drawContext.fill(cx, cy, cx + cw, cy + ch, bbg);
                    drawContext.fill(cx, cy, cx + cw, cy + 2, bborder);
                    int sel = dc.items.isEmpty() ? -1 : dc.selectedIndex;
                    String txt = sel >= 0 && sel < dc.items.size() ? dc.items.get(sel) : "";
                    drawContext.drawText(tr, txt, cx + 4, cy + Math.max(2, (ch - tr.fontHeight)/2), 0xFFFFFF, false);
                    if (dc.open) {
                        for (int i = 0; i < dc.items.size(); i++) {
                            int iy = cy + ch * (i + 1);
                            drawContext.fill(cx, iy, cx + cw, iy + ch, 0xDD202020);
                            drawContext.drawText(tr, dc.items.get(i), cx + 4, iy + Math.max(2, (ch - tr.fontHeight)/2), 0xFFFFFF, false);
                        }
                    }
                } else if (c instanceof ClientRuntime.ListBoxComponent lb) {
                    drawContext.fill(cx, cy, cx + cw, cy + ch, 0xFF1F1F1F);
                    int visible = Math.max(1, ch / Math.max(1, tr.fontHeight));
                    int total = Math.max(1, lb.items.size());
                    int start = Math.min(total - visible, (int) Math.round(lb.scroll * Math.max(0, total - visible)));
                    for (int i = 0; i < visible; i++) {
                        int idx = start + i;
                        if (idx >= 0 && idx < lb.items.size()) {
                            int iy = cy + i * tr.fontHeight;
                            drawContext.drawText(tr, lb.items.get(idx), cx + 4, iy, 0xFFFFFF, false);
                        }
                    }
                } else if (c instanceof ClientRuntime.MenuImageComponent mic) {
                    if (mic.texture != null) {
                        int w = cw;
                        int h = ch;
                        drawContext.drawTexture(RenderPipelines.GUI_TEXTURED, mic.texture, cx, cy, 0.0f, 0.0f, w, h, w, h);
                    }
                } else if (c instanceof ClientRuntime.IconButtonComponent ibc) {
                    drawContext.fill(cx, cy, cx + cw, cy + ch, 0xFF2A2A2A);
                    if (ibc.texture != null) {
                        int sz = Math.min(cw, ch) - 4;
                        drawContext.drawTexture(RenderPipelines.GUI_TEXTURED, ibc.texture, cx + 2, cy + 2, 0.0f, 0.0f, sz, sz, sz, sz);
                    }
                    if (ibc.text != null && !ibc.text.isEmpty()) drawContext.drawText(tr, ibc.text, cx + Math.max(4, (cw - tr.getWidth(ibc.text))/2), cy + Math.max(2, (ch - tr.fontHeight)/2), 0xFFFFFF, false);
                } else if (c instanceof ClientRuntime.ToggleComponent tc) {
                    int bgc = 0xFF333333;
                    drawContext.fill(cx, cy, cx + cw, cy + ch, bgc);
                    if (tc.on) drawContext.fill(cx + 2, cy + 2, cx + cw - 2, cy + ch - 2, 0xFF66FF66);
                } else if (c instanceof ClientRuntime.SpinnerComponent spc) {
                    drawContext.fill(cx, cy, cx + cw, cy + ch, 0xFF2A2A2A);
                    int btnW = Math.min(20, cw/3);
                    drawContext.fill(cx + cw - btnW, cy, cx + cw, cy + ch, 0xFF444444);
                    drawContext.fill(cx, cy, cx + btnW, cy + ch, 0xFF444444);
                    String val = String.valueOf(spc.value);
                    drawContext.drawText(tr, val, cx + Math.max(4, (cw - btnW - tr.getWidth(val))/2), cy + Math.max(2, (ch - tr.fontHeight)/2), 0xFFFFFF, false);
                } else if (c instanceof ClientRuntime.ColorPickerComponent cpc) {
                    int col = cpc.color | 0xFF000000;
                    drawContext.fill(cx, cy, cx + cw, cy + ch, col);
                } else if (c instanceof ClientRuntime.CanvasComponent cnc) {
                    drawContext.fill(cx, cy, cx + cw, cy + ch, 0xFF111111);
                    for (List<double[]> stroke : cnc.strokes) {
                        for (int si = 1; si < stroke.size(); si++) {
                            double[] a = stroke.get(si - 1);
                            double[] b = stroke.get(si);
                            int ax = cx + (int) Math.round(a[0] * cw);
                            int ay = cy + (int) Math.round(a[1] * ch);
                            int bx = cx + (int) Math.round(b[0] * cw);
                            int by = cy + (int) Math.round(b[1] * ch);
                            drawLine(drawContext, ax, ay, bx, by, 2.0, 0xFFFFFFFF);
                        }
                    }
                } else if (c instanceof ClientRuntime.TabsComponent tabs) {
                    int tabCount = Math.max(1, tabs.tabs.size());
                    int tw = cw / Math.max(1, tabCount);
                    for (int ti = 0; ti < tabCount; ti++) {
                        int tx = cx + ti * tw;
                        int tcol = (ti == tabs.activeIndex) ? 0xFF3A3A3A : 0xFF2A2A2A;
                        drawContext.fill(tx, cy, tx + tw, cy + ch/4, tcol);
                        if (ti < tabs.tabs.size()) drawContext.drawText(tr, tabs.tabs.get(ti), tx + 4, cy + 2, 0xFFFFFF, false);
                    }
                } else if (c instanceof ClientRuntime.PanelComponent pc) {
                    drawContext.fill(cx, cy, cx + cw, cy + ch, 0xFF171717);
                }
            }
            // tooltips: show simple tooltip for hovered component
            try {
                double mx = runtime.mouseX();
                double my = runtime.mouseY();
                String tip = null; int tipW = 0;
                for (ClientRuntime.Menu m2 : runtime.menus().values()) {
                    if (!m2.visible()) continue;
                    int menuX2 = (int) Math.round(normalizedLength(m2.posX(), width));
                    int menuY2 = (int) Math.round(normalizedLength(m2.posY(), height));
                    int menuW2 = (int) Math.round(normalizedLength(m2.widthNorm(), width));
                    int menuH2 = (int) Math.round(normalizedLength(m2.heightNorm(), height));
                    for (ClientRuntime.Component c2 : m2.components().values()) {
                        int cx2 = menuX2 + (int) Math.round(normalizedLength(c2.x, menuW2));
                        int cy2 = menuY2 + (int) Math.round(normalizedLength(c2.y, menuH2));
                        int cw2 = (int) Math.round(normalizedLength(c2.w, menuW2));
                        int ch2 = (int) Math.round(normalizedLength(c2.h, menuH2));
                        if (mx >= cx2 && mx <= cx2 + cw2 && my >= cy2 && my <= cy2 + ch2) {
                            tip = runtime.tooltips().get(c2.handle);
                            if (tip != null) tipW = tr.getWidth(tip);
                            break;
                        }
                    }
                    if (tip != null) break;
                }
                if (tip != null && !tip.isEmpty()) {
                    int tx = (int) Math.round(mx) + 8;
                    int ty = (int) Math.round(my) + 8;
                    drawContext.fill(tx - 4, ty - 4, tx + tipW + 8, ty + tr.fontHeight + 4, 0xDD202020);
                    drawContext.drawText(tr, tip, tx + 4, ty, 0xFFFFFF, false);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static List<ScreenPoint> projectBox(ClientRuntime.Rect3D rect, int width, int height) {
        double minX = Math.min(rect.x1(), rect.x2());
        double minY = Math.min(rect.y1(), rect.y2());
        double minZ = Math.min(rect.z1(), rect.z2());
        double maxX = Math.max(rect.x1(), rect.x2());
        double maxY = Math.max(rect.y1(), rect.y2());
        double maxZ = Math.max(rect.z1(), rect.z2());

        double[][] vertices = {
                {minX, minY, minZ}, {maxX, minY, minZ}, {maxX, maxY, minZ}, {minX, maxY, minZ},
                {minX, minY, maxZ}, {maxX, minY, maxZ}, {maxX, maxY, maxZ}, {minX, maxY, maxZ}
        };

        List<ScreenPoint> points = new ArrayList<>(8);
        for (double[] vertex : vertices) {
            ScreenPoint point = worldToScreen(vertex[0], vertex[1], vertex[2], width, height);
            if (point == null) return java.util.Collections.emptyList();
            points.add(point);
        }
        return points;
    }

    private static ScreenPoint worldToScreen(double x, double y, double z, int width, int height) {
        MinecraftClient client = MinecraftClient.getInstance();
        Vec3d cameraPos = new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ());

        double dx = x - cameraPos.x;
        double dy = y - cameraPos.y;
        double dz = z - cameraPos.z;

        double yaw = Math.toRadians(client.gameRenderer.getCamera().getYaw());
        double pitch = Math.toRadians(client.gameRenderer.getCamera().getPitch());

        // Use the camera yaw directly so world-to-view rotation moves
        // world objects in the opposite direction of camera rotation
        // (turn left -> objects appear to move right). The previous
        // implementation used a negated yaw which produced inverted
        // horizontal motion.
        double cosYaw = Math.cos(yaw);
        double sinYaw = Math.sin(yaw);

        double x1 = dx * cosYaw - dz * sinYaw;
        double z1 = dx * sinYaw + dz * cosYaw;

        double cosPitch = Math.cos(-pitch);
        double sinPitch = Math.sin(-pitch);

        double y1 = dy * cosPitch - z1 * sinPitch;
        double z2 = dy * sinPitch + z1 * cosPitch;

        if (z2 <= 0.05) return null;

        double fov = client.options.getFov().getValue();
        double focal = (height / 2.0) / Math.tan(Math.toRadians(fov / 2.0));

        int sx = (int) Math.round((width / 2.0) + (x1 * focal) / z2);
        int sy = (int) Math.round((height / 2.0) - (y1 * focal) / z2);
        return new ScreenPoint(sx, sy);
    }

    private static void drawRect(DrawContext drawContext, int width, int height, ClientRuntime.Rect2D rect) {
        int x1 = toScreenX(rect.x1(), width);
        int y1 = toScreenY(rect.y1(), height);
        int x2 = toScreenX(rect.x2(), width);
        int y2 = toScreenY(rect.y2(), height);

        int minX = Math.min(x1, x2);
        int maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2);
        int maxY = Math.max(y1, y2);

        if (rect.width() <= 0.0) {
            drawContext.fill(minX, minY, maxX, maxY, rect.color());
            return;
        }

        int thickness = Math.max(1, (int) Math.round(rect.width()));
        drawContext.fill(minX, minY, maxX, minY + thickness, rect.color());
        drawContext.fill(minX, maxY - thickness, maxX, maxY, rect.color());
        drawContext.fill(minX, minY, minX + thickness, maxY, rect.color());
        drawContext.fill(maxX - thickness, minY, maxX, maxY, rect.color());
    }

    private static void drawLine(DrawContext drawContext, int x1, int y1, int x2, int y2, double width, int color) {
        // Use Euclidean length for sampling so diagonal lines are
        // sampled more densely (reduces blocky, pixelated appearance).
        double dx = x2 - x1;
        double dy = y2 - y1;
        int steps = Math.max(1, Math.min((int) Math.ceil(Math.hypot(dx, dy)), 4096));
        int radius = Math.max(1, (int) Math.ceil(width / 2.0));
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0.0 : (double) i / steps;
            int x = (int) Math.round(x1 + dx * t);
            int y = (int) Math.round(y1 + dy * t);
            drawContext.fill(x - radius, y - radius, x + radius + 1, y + radius + 1, color);
        }
    }

    private static void drawCircle(DrawContext drawContext, int centerX, int centerY, int radius, int color) {
        // Clamp to a sane maximum: a projected 3D radius (or a bad projection)
        // can be enormous, and the nested loop below is O(r^2) and would hang
        // the render thread at 100% CPU.
        radius = Math.max(1, Math.min(radius, 4096));
        int r2 = radius * radius;
        for (int y = -radius; y <= radius; y++) {
            for (int x = -radius; x <= radius; x++) {
                if ((x * x) + (y * y) <= r2) {
                    drawContext.fill(centerX + x, centerY + y, centerX + x + 1, centerY + y + 1, color);
                }
            }
        }
    }

    private static int toScreenX(double value, int width) { return (int) Math.round(normalizedLength(value, width)); }
    private static int toScreenY(double value, int height) { return (int) Math.round(normalizedLength(value, height)); }
    private static double normalizedLength(double value, int scale) { if (Math.abs(value) <= 1.0) return value * scale; return value; }

    private record ScreenPoint(int x, int y) {}
}
