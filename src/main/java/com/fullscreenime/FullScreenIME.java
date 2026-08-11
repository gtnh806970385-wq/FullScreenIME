package com.fullscreenime;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(
        modid = "fullscreenime",
        version = "1.0.4",
        name = "FullScreenIME",
        acceptedMinecraftVersions = "[1.7.10]",
        acceptableRemoteVersions = "*",
        dependencies = "required-after:unimixins;after:NotEnoughItems"
)
public class FullScreenIME {
    public static final Logger LOG = LogManager.getLogger("FullScreenIME");

    @SidedProxy(
            clientSide = "com.fullscreenime.ClientProxy",
            serverSide = "com.fullscreenime.CommonProxy"
    )
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }
}
