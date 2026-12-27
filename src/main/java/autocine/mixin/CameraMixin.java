package autocine.mixin;

import autocine.Director;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow protected abstract void setPosition(Vec3 pos);
    @Shadow protected abstract void setRotation(float yRot, float xRot);

    // Runs after the game has placed its camera, then moves it to the cinematic one.
    @Inject(method = "setup", at = @At("TAIL"))
    private void autocine$apply(CallbackInfo ci) {
        Director.Frame frame = Director.frame();
        if (frame == null) return;
        setRotation(frame.yaw(), frame.pitch());
        setPosition(frame.pos());
    }
}
