package dev.pigalot.cobbleboosters.clienttest.mixin;

import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Test clients open their window without taking focus. Minecraft only grabs the mouse while its window is focused, so
 * a test run never takes the keyboard or mouse from whoever is using the computer. Clicking into the window still
 * focuses it as normal.
 */
@Mixin(Window.class)
public abstract class NoFocusWindowMixin {
    @Inject(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J", remap = false),
        remap = false
    )
    private void cobbleboosters$noFocus(CallbackInfo ci) {
        if (!"true".equals(System.getProperty("cobbleboosters.clienttest"))) return;
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        org.slf4j.LoggerFactory.getLogger("cobbleboosters").info("Test client: opening the window without focus");
    }
}
