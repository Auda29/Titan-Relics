package de.relics.testmixin;

import de.relics.distribution.DistributionRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.nio.file.*;

/** Open a copied save through the real client flow with an incompatible journal. */
@Mixin(Minecraft.class)
public abstract class WorldLoadClientChecks {
    @Unique private int relics$ticks;
    @Unique private boolean relics$opened;

    @Inject(method="tick",at=@At("TAIL"))
    private void relics$loadCheck(CallbackInfo ci) {
        if(!Boolean.getBoolean("titan_relics.worldLoadChecks"))return;
        var client=(Minecraft)(Object)this;
        org.lwjgl.glfw.GLFW.glfwHideWindow(client.getWindow().handle());
        if(++relics$ticks<150 || relics$ticks%20!=0)return;
        try {
            if(!relics$opened) {
                if(!(client.gui.screen() instanceof TitleScreen)) {
                    if(relics$ticks>300)client.gui.setScreen(new TitleScreen());
                    return;
                }
                relics$opened=true;
                client.createWorldOpenFlows().openWorld("guard-world",()->client.gui.setScreen(new TitleScreen()));
                return;
            }
            var server=client.getSingleplayerServer();
            if(client.level==null || client.player==null || server==null)return;
            var runtime=DistributionRuntime.get(server.overworld());
            if(runtime==null || !runtime.isSuspended())throw new AssertionError("Expected suspended Relic planning");
            Path journal=Path.of("saves/guard-world/data/titan_relics_distribution_v1.json");
            if(Files.mismatch(journal,Path.of("expected-journal.json"))!=-1)throw new AssertionError("Altered journal was rewritten");
            Files.writeString(Path.of("world-load-proof.txt"),"PASS integrated world joined with Relic planning suspended and journal byte-identical\n");
            client.stop();
        }catch(Exception error) {
            throw new IllegalStateException("Real world-load client probe",error);
        }
    }
}
