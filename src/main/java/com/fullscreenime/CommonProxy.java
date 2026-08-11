package com.fullscreenime;

import cpw.mods.fml.common.event.FMLPreInitializationEvent;

public class CommonProxy {
    public void preInit(FMLPreInitializationEvent event) {
        FullScreenIME.LOG.info("FullScreenIME is a Client side only mod, skip loading on server...");
    }
}
