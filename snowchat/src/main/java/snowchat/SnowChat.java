package snowchat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;

public class SnowChat implements ClientModInitializer {
    private static final int FLAKES = 220;
    private static final float MAX_SNOW = 40;   // высота сугроба, пиксели
    private static final float MAX_R = 32;      // радиус самого большого кома
    private static final int MAX_BALLS = 30;

    private static class Flake { float x, y, speed, phase; int size; }
    private static class Ball { float x, y, r, vy; }

    private final Random random = new Random();
    private final List<Flake> flakes = new ArrayList<>();
    private final List<Ball> balls = new ArrayList<>();
    private float[] snow = new float[0];
    private long lastTime;
    private Ball held;
    private float mouseX, mouseY;
    private int width, height;

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof ChatScreen)) return;
            resize(w, h);
            lastTime = System.nanoTime();
            held = null;

            ScreenEvents.afterRender(screen).register((s, g, mx, my, delta) -> {
                long now = System.nanoTime();
                float dt = Math.min(0.05F, (now - lastTime) / 1_000_000_000F);
                lastTime = now;
                update(dt);
                drag(mx, my);
                draw(g);
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, e) ->
                    !click((float) e.x(), (float) e.y(), e.button()));
            ScreenMouseEvents.afterMouseRelease(screen).register((s, e, consumed) -> {
                if (e.button() == 0) held = null;
                return consumed;
            });
            // чат закрыли: всё сбрасывается
            ScreenEvents.remove(screen).register(s -> reset());
        });
    }

    private void reset() {
        balls.clear();
        flakes.clear();
        Arrays.fill(snow, 0);
        held = null;
    }

    private int floor() { return height - 14; }

    private void resize(int w, int h) {
        width = w;
        height = h;
        snow = Arrays.copyOf(snow, w);
        if (flakes.isEmpty()) {
            for (int i = 0; i < FLAKES; i++) {
                Flake f = new Flake();
                spawn(f);
                f.y = random.nextFloat() * floor();
                flakes.add(f);
            }
        }
    }

    private void spawn(Flake f) {
        f.x = random.nextFloat() * width;
        f.y = -4;
        f.speed = 25 + random.nextFloat() * 35;
        f.phase = random.nextFloat() * 6.28F;
        f.size = 2 + random.nextInt(3);
    }

    private void update(float dt) {
        for (Flake f : flakes) {
            f.phase += dt * 2;
            f.x += Math.sin(f.phase) * 8 * dt;
            f.y += f.speed * dt;
            int x = (int) f.x;
            float top = floor() - (x >= 0 && x < width ? snow[x] : 0);
            if (f.y >= top) {
                for (int i = -6; i <= 6; i++) {
                    int j = x + i;
                    if (j >= 0 && j < width) {
                        snow[j] = Math.min(MAX_SNOW, snow[j] + f.size * (7 - Math.abs(i)) * 0.06F);
                    }
                }
                spawn(f);
            }
        }

        // комки падают и встают друг на друга, считаем снизу вверх
        balls.sort(Comparator.comparingDouble((Ball b) -> -b.y));
        for (Ball b : balls) {
            if (b == held) continue;
            float rest = floor() - b.r;
            Ball under = null;
            for (Ball o : balls) {
                if (o == b || o == held || o.y <= b.y || Math.abs(o.x - b.x) >= o.r * 0.9F) continue;
                float top = o.y - (o.r + b.r) * 0.8F;
                if (top < rest) { rest = top; under = o; }
            }
            b.vy += 400 * dt;
            b.y += b.vy * dt;
            if (b.y >= rest) {
                b.y = rest;
                b.vy = 0;
                if (under != null) b.x += (under.x - b.x) * Math.min(1, dt * 8);
            }
        }
    }

    private boolean click(float x, float y, int button) {
        mouseX = x;
        mouseY = y;
        Ball hit = null;
        for (Ball b : balls) {
            if ((x - b.x) * (x - b.x) + (y - b.y) * (y - b.y) <= b.r * b.r) hit = b;
        }
        if (button == 1 && hit != null) {
            balls.remove(hit);
            return true;
        }
        if (button != 0) return false;
        if (hit == null) {
            int i = (int) x;
            if (i < 0 || i >= width || snow[i] < 1 || y >= floor()
                    || y < floor() - Math.max(12, snow[i]) || balls.size() >= MAX_BALLS) return false;
            hit = new Ball();
            hit.x = x;
            hit.r = 4;
            hit.y = floor() - hit.r;
            balls.add(hit);
        }
        held = hit;
        held.vy = 0;
        return true;
    }

    private void drag(float mx, float my) {
        if (held == null) return;
        float dx = Math.abs(mx - mouseX);
        mouseX = mx;
        mouseY = my;
        held.x = Math.max(held.r, Math.min(width - held.r, mx));
        boolean rolling = mouseY > floor() - Math.max(MAX_SNOW, held.r * 2);
        if (!rolling) {             // подняли в воздух
            held.y = my;
            return;
        }
        held.y = floor() - held.r;  // катим по строке
        if (dx <= 0) return;
        int from = Math.max(0, (int) (held.x - held.r));
        int to = Math.min(width - 1, (int) (held.x + held.r));
        float sum = 0;
        for (int i = from; i <= to; i++) sum += snow[i];
        float depth = sum / Math.max(1, to - from + 1);
        // мало снега: растёт медленно, много: быстро
        held.r = Math.min(MAX_R, held.r + Math.min(dx, 20) * depth * 0.006F);
        float eaten = Math.min(1, dx / 8) * 3;
        for (int i = from; i <= to; i++) snow[i] = Math.max(0, snow[i] - eaten);
    }

    private void draw(GuiGraphics g) {
        int floor = floor();
        for (int x = 0; x < width; x++) {
            int h = Math.round(snow[x]);
            if (h > 0) g.fill(x, floor - h, x + 1, floor, 0xFFEFF5F6);
        }
        for (Ball b : balls) {
            int x = Math.round(b.x), y = Math.round(b.y), r = Math.round(b.r);
            circle(g, x, y, r + 1, 0xFF9FB4C8);
            circle(g, x, y, r - 1, 0xFFFFFFFF);
            decorate(g, b, x, y, r);
        }
        for (Flake f : flakes) {
            g.fill((int) f.x, (int) f.y, (int) f.x + f.size, (int) f.y + f.size, 0xCCFFFFFF);
        }
    }

    /** Лицо у верхнего кома, пуговицы и руки у кома под головой. */
    private void decorate(GuiGraphics g, Ball b, int x, int y, int r) {
        if (b == held || r < 6) return;
        boolean above = false, below = false;
        for (Ball o : balls) {
            if (o == b || o == held || Math.abs(o.x - b.x) >= Math.max(o.r, b.r) * 0.6F
                    || Math.abs(o.y - b.y) > o.r + b.r) continue;
            if (o.y < b.y) above = true; else below = true;
        }
        if (!below) return;
        int e = Math.max(1, r / 8);
        if (!above) {
            g.fill(x - r / 3 - e, y - r / 4 - e, x - r / 3 + e, y - r / 4 + e, 0xFF202020);
            g.fill(x + r / 3 - e, y - r / 4 - e, x + r / 3 + e, y - r / 4 + e, 0xFF202020);
            g.fill(x, y, x + r * 2 / 3, y + e + 1, 0xFFFF8C1A);                  // нос-морковка
            g.fill(x - r, y - r, x + r, y - r + 2, 0xFF333333);                  // шляпа
            g.fill(x - r / 2, y - r * 3 / 2, x + r / 2, y - r, 0xFF333333);
        } else {
            for (int i = -1; i <= 1; i++) {
                g.fill(x - e, y + i * r / 3 - e, x + e, y + i * r / 3 + e, 0xFF202020);
            }
            g.fill(x - r * 2, y - 1, x - r, y + 1, 0xFF7A5232);
            g.fill(x + r, y - 1, x + r * 2, y + 1, 0xFF7A5232);
        }
    }

    private void circle(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int w = (int) Math.sqrt(r * r - dy * dy + r * 0.8F);
            g.fill(cx - w, cy + dy, cx + w + 1, cy + dy + 1, color);
        }
    }
}
