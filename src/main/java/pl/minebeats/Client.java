package pl.minebeats;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod.EventBusSubscriber(modid = "minebeats", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class Client {
    static final KeyMapping OPEN = new KeyMapping("MineBeats Studio", InputConstants.KEY_J, "MineBeats");
    static Engine engine;

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent e) {
        e.register(OPEN);
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent e) {
        engine = new Engine(FMLPaths.GAMEDIR.get().resolve("musicstudio"));
        engine.load();
        engine.start();
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent t) -> {
            while (OPEN.consumeClick()) Minecraft.getInstance().setScreen(new StudioScreen(engine));
        });
    }
}
