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

/** Reads what is happening around the subject, picks a shot and places the camera. */
public final class Director {
    public record Frame(Vec3 pos, float yaw, float pitch) {}

    private enum Scene { FIGHT, DIALOGUE, CROWD, INDOOR, WALK, IDLE }
    private enum Shot { ORBIT, CHASE, FRONT, SIDE, LOW, DRONE, FLYBY, SHOULDER, TWO_SHOT, CLOSE }

    private static final Random RANDOM = new Random();
    private static final int[] SWINGS = {0, 30, -30, 60, -60, 100, -100, 150, -150, 180};

    private static boolean active, hold, cut;
    private static Scene scene = Scene.IDLE;
    private static Shot shot = Shot.ORBIT;
    private static Player target, partner;
    private static double shotStart, lastTime, lastFight = -100, side = 1, swing;
    private static Vec3 camera, flybyPoint;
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
            say(mc, "AutoCine: no player to film");
            return;
        }
        target = players.get(0);
        oldCameraType = mc.options.getCameraType();
        oldHideGui = mc.options.hideGui;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.options.hideGui = true;
        active = true;
        hold = false;
        lastFight = -100;
        lastTime = now(mc);
        scene = read(mc, lastTime);
        startShot(pick(), lastTime);
    }

    public static void stop() {
        if (!active) return;
        active = false;
        target = null;
        partner = null;
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(oldCameraType);
        mc.options.hideGui = oldHideGui;
    }

    public static void nextShot() {
        if (active) startShot(pick(), now(Minecraft.getInstance()));
    }

    /** Keeps the current shot until pressed again. */
    public static void toggleHold() {
        if (!active) return;
        hold = !hold;
        if (!hold) shotStart = now(Minecraft.getInstance());
    }

    public static void nextTarget() {
        if (!active) return;
        List<Player> players = subjects(Minecraft.getInstance());
        if (players.isEmpty()) return;
        target = players.get((players.indexOf(target) + 1) % players.size());
        cut = true;
        flybyPoint = null;
    }

    private static void say(Minecraft mc, String text) {
        mc.player.displayClientMessage(Component.literal(text), true);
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

    private static double now(Minecraft mc) {
        return (mc.level.getGameTime() + mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)) / 20.0;
    }

    private static double speed(Player p) {
        return Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
    }

    private static Scene read(Minecraft mc, double time) {
        Player nearest = null;
        int close = 0;
        for (Player p : subjects(mc)) {
            if (p == target) continue;
            double d = p.distanceTo(target);
            if (d < 10) close++;
            if (d < 6 && (nearest == null || d < nearest.distanceTo(target))) nearest = p;
        }
        partner = nearest;

        if (partner != null && (partner.swinging || target.swinging)
                && (partner.hurtTime > 0 || target.hurtTime > 0)) {
            lastFight = time;
        }
        if (partner != null && time - lastFight < 3) return Scene.FIGHT;
        if (partner != null && partner.distanceTo(target) < 4 && speed(target) < 0.03 && speed(partner) < 0.03) {
            Vec3 toPartner = partner.getEyePosition().subtract(target.getEyePosition()).normalize();
            if (target.getLookAngle().dot(toPartner) > 0.6 && partner.getLookAngle().dot(toPartner) < -0.6) {
                return Scene.DIALOGUE;
            }
        }
        if (close >= 3) return Scene.CROWD;
        Vec3 eye = target.getEyePosition();
        if (blocked(mc, eye, eye.add(0, 5, 0))) return Scene.INDOOR;
        return speed(target) > 0.08 ? Scene.WALK : Scene.IDLE;
    }

    private static Shot pick() {
        Shot[] choices = switch (scene) {
            case FIGHT -> new Shot[] {Shot.ORBIT, Shot.SIDE, Shot.LOW, Shot.SHOULDER};
            case DIALOGUE -> new Shot[] {Shot.SHOULDER, Shot.TWO_SHOT, Shot.CLOSE};
            case CROWD -> new Shot[] {Shot.DRONE, Shot.ORBIT, Shot.FLYBY};
            case INDOOR -> new Shot[] {Shot.CHASE, Shot.CLOSE, Shot.FRONT, Shot.SIDE};
            case WALK -> new Shot[] {Shot.CHASE, Shot.FRONT, Shot.SIDE, Shot.LOW, Shot.FLYBY};
            case IDLE -> new Shot[] {Shot.ORBIT, Shot.CLOSE, Shot.DRONE, Shot.FRONT};
        };
        Shot next;
        do {
            next = choices[RANDOM.nextInt(choices.length)];
        } while (next == shot);
        return next;
    }

    private static double length() {
        return switch (scene) {
            case FIGHT -> 3.0;
            case DIALOGUE -> 4.5;
            default -> 6.0;
        };
    }

    private static void startShot(Shot next, double time) {
        shot = next;
        shotStart = time;
        // Stay on the same side of two people, so they don't swap places on screen.
        if (scene != Scene.FIGHT && scene != Scene.DIALOGUE) side = RANDOM.nextBoolean() ? 1 : -1;
        flybyPoint = null;
        swing = Double.NaN;
        cut = true;
    }

    private static boolean blocked(Minecraft mc, Vec3 from, Vec3 to) {
        return mc.level.clip(new ClipContext(from, to,
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target)).getType() != HitResult.Type.MISS;
    }

    private static Vec3 turn(Vec3 v, double degrees) {
        double a = Math.toRadians(degrees), c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c - v.z * s, v.y, v.x * s + v.z * c);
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
        boolean jumped = time < lastTime || time - lastTime > 1.0;
        if (jumped) {
            lastFight = -100;
            lastTime = time;
        }

        Scene seen = read(mc, time);
        boolean changed = seen != scene && (seen == Scene.FIGHT || time - shotStart > 2.0);
        if (changed) scene = seen;
        if (jumped || (!hold && (changed || time - shotStart > length()))) startShot(pick(), time);

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 head = target.getPosition(partial).add(0, target.getEyeHeight() * 0.85, 0);
        double yaw = Math.toRadians(target.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 focus = head;
        double gap = 0;

        // With two people, frame the line between them.
        Vec3 other = partner == null ? null : partner.getPosition(partial).add(0, partner.getEyeHeight() * 0.85, 0);
        if (other != null && (scene == Scene.FIGHT || scene == Scene.DIALOGUE)) {
            Vec3 line = new Vec3(other.x - head.x, 0, other.z - head.z);
            gap = line.length();
            if (gap > 0.1) forward = line.normalize();
            focus = head.add(other).scale(0.5);
        }
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        double t = time - shotStart;

        Vec3 wanted = switch (shot) {
            case ORBIT -> focus.add(turn(forward, 90 * side + t * 26 * side).scale(4.0 + gap * 0.6)).add(0, 1.0, 0);
            case CHASE -> focus.add(forward.scale(-3.8)).add(right.scale(side * 1.1)).add(0, 0.9, 0);
            case FRONT -> focus.add(forward.scale(2.6 + t * 0.35)).add(right.scale(side * 0.8)).add(0, 0.3, 0);
            case SIDE -> focus.add(right.scale(side * (3.5 + gap * 0.7))).add(0, 0.2, 0);
            case LOW -> focus.add(right.scale(side * 2.8)).add(forward.scale(1.5 - t * 0.4)).add(0, -0.9, 0);
            case DRONE -> focus.add(forward.scale(-3.0 - t * 0.5)).add(0, 5.0 + t * 0.6, 0);
            case SHOULDER -> head.add(forward.scale(-1.4)).add(right.scale(side * 0.9)).add(0, 0.35, 0);
            case TWO_SHOT -> focus.add(right.scale(side * (2.2 + gap * 0.8 - t * 0.1))).add(0, 0.1, 0);
            case CLOSE -> head.add(forward.scale(1.8 - t * 0.08)).add(right.scale(side * 0.7)).add(0, 0.05, 0);
            case FLYBY -> {
                if (flybyPoint == null || flybyPoint.distanceToSqr(focus) > 400) {
                    flybyPoint = focus.add(forward.scale(6)).add(right.scale(side * 4)).add(0, 1.5, 0);
                }
                yield flybyPoint;
            }
        };

        // At the start of a shot, swing around the subject until there is a clear view.
        Vec3 offset = wanted.subtract(focus);
        if (Double.isNaN(swing)) {
            swing = 0;
            for (int angle : SWINGS) {
                if (!blocked(mc, focus, focus.add(turn(offset, angle)))) {
                    swing = angle;
                    break;
                }
            }
        }
        wanted = focus.add(turn(offset, swing));
        HitResult hit = mc.level.clip(new ClipContext(focus, wanted,
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target));
        if (hit.getType() != HitResult.Type.MISS) {
            wanted = focus.add(hit.getLocation().subtract(focus).scale(0.85));
        }

        // Glide inside a shot, jump cleanly between shots.
        double smoothing = 1.0 - Math.exp(-6.0 * Math.max(0, time - lastTime));
        camera = cut || camera == null ? wanted : camera.add(wanted.subtract(camera).scale(smoothing));
        cut = false;
        lastTime = time;

        Vec3 look = (shot == Shot.SHOULDER && other != null ? other : focus).subtract(camera);
        float camYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float camPitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z)));
        return new Frame(camera, camYaw, camPitch);
    }

    private Director() {}
}
