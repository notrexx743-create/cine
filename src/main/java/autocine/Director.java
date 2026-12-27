package autocine;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** Chooses cinematic shots and works out where the camera goes each frame. */
public final class Director {
    public record Frame(Vec3 pos, float yaw, float pitch) {}

    private enum Shot { ORBIT, CHASE, FRONT, LOW_SIDE, DRONE, FLYBY }

    private static final double SHOT_SECONDS = 6.0;
    private static final Random RANDOM = new Random();

    private static boolean active;
    private static Shot shot = Shot.ORBIT;
    private static Player target;
    private static double shotStart, lastTime, side = 1;
    private static Vec3 camera, flybyPoint;
    private static boolean cut;
    private static CameraType oldCameraType;
    private static boolean oldHideGui;

    public static void toggle() {
        if (active) {
            stop();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        List<Player> players = subjects(mc);
        if (players.isEmpty()) {
            mc.player.displayClientMessage(Component.literal("AutoCine: no player to film"), true);
            return;
        }
        target = players.get(0);
        oldCameraType = mc.options.getCameraType();
        oldHideGui = mc.options.hideGui;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.options.hideGui = true;
        active = true;
        startShot(Shot.ORBIT, now(mc));
    }

    public static void stop() {
        if (!active) return;
        active = false;
        target = null;
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(oldCameraType);
        mc.options.hideGui = oldHideGui;
    }

    public static void nextShot() {
        if (!active) return;
        Shot[] all = Shot.values();
        Shot pick = all[(shot.ordinal() + 1 + RANDOM.nextInt(all.length - 1)) % all.length];
        startShot(pick, now(Minecraft.getInstance()));
    }

    public static void nextTarget() {
        if (!active) return;
        List<Player> players = subjects(Minecraft.getInstance());
        if (players.isEmpty()) return;
        target = players.get((players.indexOf(target) + 1) % players.size());
        cut = true;
        flybyPoint = null;
    }

    /** In a replay you are a spectator, so film the recorded players instead of yourself. */
    private static List<Player> subjects(Minecraft mc) {
        List<Player> list = new ArrayList<>();
        for (Player p : mc.level.players()) {
            if (!p.isSpectator() && !p.isInvisible()) list.add(p);
        }
        list.sort(Comparator.comparingDouble((Player p) -> p == mc.player ? -1 : p.distanceToSqr(mc.player)));
        return list;
    }

    /** Game time in seconds, so shots pause and speed up together with a replay. */
    private static double now(Minecraft mc) {
        return (mc.level.getGameTime() + mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)) / 20.0;
    }

    private static void startShot(Shot next, double time) {
        shot = next;
        shotStart = time;
        lastTime = time;
        side = RANDOM.nextBoolean() ? 1 : -1;
        flybyPoint = null;
        cut = true;
    }

    public static Frame frame() {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.level == null || mc.player == null) return null;

        if (target == null || target.isRemoved() || target.level() != mc.level) {
            List<Player> players = subjects(mc);
            if (players.isEmpty()) return null;
            target = players.get(0);
            cut = true;
            flybyPoint = null;
        }

        double time = now(mc);
        // A jump on the replay timeline, or the shot has run its length.
        if (time < lastTime || time - lastTime > 1.0) startShot(shot, time);
        if (time - shotStart > SHOT_SECONDS) nextShot();

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 focus = target.getPosition(partial).add(0, target.getEyeHeight() * 0.8, 0);
        double yaw = Math.toRadians(target.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        double t = time - shotStart;

        Vec3 wanted = switch (shot) {
            case ORBIT -> {
                double a = yaw + side * t * 0.45;
                yield focus.add(Math.cos(a) * 4.5, 1.2, Math.sin(a) * 4.5);
            }
            case CHASE -> focus.add(forward.scale(-4.0)).add(right.scale(side * 1.2)).add(0, 1.0, 0);
            case FRONT -> focus.add(forward.scale(2.5 + t * 0.4)).add(right.scale(side * 0.8)).add(0, 0.3, 0);
            case LOW_SIDE -> focus.add(right.scale(side * 3.5)).add(forward.scale(1.5 - t * 0.4)).add(0, -0.9, 0);
            case DRONE -> focus.add(forward.scale(-3.0 - t * 0.5)).add(0, 5.0 + t * 0.6, 0);
            case FLYBY -> {
                if (flybyPoint == null || flybyPoint.distanceToSqr(focus) > 400) {
                    flybyPoint = focus.add(forward.scale(6)).add(right.scale(side * 4)).add(0, 1.5, 0);
                }
                yield flybyPoint;
            }
        };

        // Keep the camera out of walls.
        HitResult hit = mc.level.clip(new ClipContext(focus, wanted,
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target));
        if (hit.getType() != HitResult.Type.MISS) {
            wanted = focus.add(hit.getLocation().subtract(focus).scale(0.85));
        }

        // Glide inside a shot, jump cleanly between shots.
        double smoothing = 1.0 - Math.exp(-6.0 * (time - lastTime));
        camera = cut || camera == null ? wanted : camera.add(wanted.subtract(camera).scale(smoothing));
        cut = false;
        lastTime = time;

        Vec3 look = focus.subtract(camera);
        float camYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float camPitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z)));
        return new Frame(camera, camYaw, camPitch);
    }

    private Director() {}
}
