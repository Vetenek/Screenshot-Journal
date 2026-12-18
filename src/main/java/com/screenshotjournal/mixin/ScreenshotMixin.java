package com.screenshotjournal.mixin;

import com.screenshotjournal.capture.ScreenshotCaptureService;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

@Mixin(Screenshot.class)
public abstract class ScreenshotMixin {
    // Matches every grab overload by name. The only Consumer argument is the message consumer.
    @ModifyVariable(method = "grab", at = @At("HEAD"), argsOnly = true, require = 0)
    private static Consumer<Component> screenshotjournal$wrapMessageConsumer(Consumer<Component> original) {
        try {
            ScreenshotCaptureService service = ScreenshotCaptureService.get();
            return service == null ? original : service.wrap(original);
        } catch (RuntimeException e) {
            return original;
        }
    }
}
