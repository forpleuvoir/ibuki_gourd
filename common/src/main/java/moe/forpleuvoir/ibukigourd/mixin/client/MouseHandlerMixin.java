package moe.forpleuvoir.ibukigourd.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import moe.forpleuvoir.ibukigourd.event.events.client.input.MouseEvent;
import moe.forpleuvoir.ibukigourd.input.InputHandler;
import moe.forpleuvoir.ibukigourd.input.MouseButton;
import moe.forpleuvoir.ibukigourd.input.MouseWheel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.sdl.SDLKeyboard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static moe.forpleuvoir.ibukigourd.input.KeyEnvironmentKt.currentEnv;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private double mousePressedTime;

    @Shadow
    private MouseButtonInfo activeButton;

    @Shadow
    public abstract double getScaledXPos(Window window);

    @Shadow
    public abstract double getScaledYPos(Window window);

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    public void onMouseButton(long handle, MouseButtonInfo rawButtonInfo, int action, CallbackInfo ci) {
        if (handle == this.minecraft.getWindow().handle()) {
            final var keyCode = MouseButton.fromCode(rawButtonInfo.button());
            if (keyCode == null) return;
            if (action == InputConstants.PRESS) {
                this.activeButton = rawButtonInfo;
                final var context = new MouseEvent.MouseKeyContext(
                        keyCode,
                        rawButtonInfo.modifiers(),
                        true,
                        keyCode.getKeyName(),
                        currentEnv()
                );
                MouseEvent.Pressed.invoker().invoke(context);
                if (context.isCancelled()) {
                    ci.cancel();
                    return;
                }
                if (!InputHandler.onKeyPress(keyCode)) ci.cancel();
            } else {
                this.activeButton = new MouseButtonInfo(-1, 0);
                final var context = new MouseEvent.MouseKeyContext(
                        keyCode,
                        rawButtonInfo.modifiers(),
                        false,
                        keyCode.getKeyName(),
                        currentEnv()
                );
                MouseEvent.Released.invoker().invoke(context);
                if (context.isCancelled()) {
                    ci.cancel();
                    return;
                }
                if (!InputHandler.onKeyRelease(keyCode)) ci.cancel();
            }
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    public void onMouseScroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        if (handle == this.minecraft.getWindow().handle()) {
            boolean discreteScroll = this.minecraft.options.discreteMouseScroll().get();
            double scrollSensitivity = this.minecraft.options.mouseWheelSensitivity().get();
            double scaledXOffset = (discreteScroll ? Math.signum(xoffset) : xoffset) * scrollSensitivity;
            double scaledYOffset = (discreteScroll ? Math.signum(yoffset) : yoffset) * scrollSensitivity;
            boolean consumed = false;
            final MouseWheel wheel = MouseWheel.fromScroll(xoffset, yoffset);
            if (wheel != null) {
                final int modifiers = SDLKeyboard.SDL_GetModState();
                final var pressContext = new MouseEvent.MouseKeyContext(
                        wheel, modifiers, true, wheel.getKeyName(), currentEnv()
                );
                MouseEvent.Pressed.invoker().invoke(pressContext);
                final boolean captured = pressContext.isCancelled();
                if (captured) {
                    consumed = true;
                } else if (!InputHandler.onKeyPress(wheel)) {
                    consumed = true;
                }

                final var releaseContext = new MouseEvent.MouseKeyContext(
                        wheel, modifiers, false, wheel.getKeyName(), currentEnv()
                );
                MouseEvent.Released.invoker().invoke(releaseContext);
                if (releaseContext.isCancelled()) {
                    consumed = true;
                }
                if (!captured && !InputHandler.onKeyRelease(wheel)) {
                    consumed = true;
                }
            }

            final var context = new MouseEvent.ScrollingContext(scaledXOffset, scaledYOffset, currentEnv());
            MouseEvent.Scrolling.invoker().invoke(context);
            if (context.isCancelled()) {
                consumed = true;
            }
            if (consumed) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    public void onMove(long handle, double xpos, double ypos, double xrel, double yrel, CallbackInfo ci) {
        if (handle == this.minecraft.getWindow().handle()) {
            var x = getScaledXPos(this.minecraft.getWindow());
            var y = getScaledYPos(this.minecraft.getWindow());
            final var movingContext = new MouseEvent.MovingContext(x, y, currentEnv());
            MouseEvent.Moving.invoker().invoke(movingContext);
            if (movingContext.isCancelled()) {
                ci.cancel();
                return;
            }
            if (this.activeButton != null && this.activeButton.button() != -1 && this.mousePressedTime > 0.0) {
                final var keyCode = MouseButton.fromCode(activeButton.button());
                if (keyCode == null) return;
                final var draggingContext = new MouseEvent.DraggingContext(keyCode, keyCode.getKeyName(), x, y, currentEnv());
                MouseEvent.Dragging.invoker().invoke(draggingContext);
                if (draggingContext.isCancelled()) {
                    ci.cancel();
                }
            }
        }
    }
}
