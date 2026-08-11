package com.fullscreenime;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import java.io.File;
import java.util.Arrays;

public class Config {
    // API
    public static Property API_Windows = null;
    public static Property UiLess_Windows = null;
    // General
    public static Property TurnOffOnMouseMove = null;
    public static Property DefaultOn = null;
    public static Property ForceEnglishOnOpen = null;
    // Mode Text
    public static Property AlphaModeText = null;
    public static Property NativeModeText = null;

    public static void synchronizeConfiguration(File configFile) {
        Configuration configuration = new Configuration(configFile);

        API_Windows = configuration.get("API",
                "Windows",
                "Imm32",
                "Config the API to use in Windows platform (TextServiceFramework, Imm32)"
        );
        API_Windows.setValidValues(new String[]{"TextServiceFramework", "Imm32"});
        if (Arrays.stream(API_Windows.getValidValues()).noneMatch(it -> it.equals(API_Windows.getString())))
            API_Windows.set(API_Windows.getDefault());
        API_Windows.setRequiresMcRestart(true);

        UiLess_Windows = configuration.get("UiLess",
                "Windows",
                true,
                "Config if render CandidateList in game");

        TurnOffOnMouseMove = configuration.get("General",
                "TurnOffOnMouseMove",
                false,
                "Turn off InputMethod on mouse move");

        DefaultOn = configuration.get("General",
                "DefaultOn",
                true,
                "Enable the InputMethod by default at game start (no need to press F6)");

        ForceEnglishOnOpen = configuration.get("General",
                "ForceEnglishOnOpen",
                true,
                "Force AlphaNumeric (English) input mode whenever the current screen changes "
                        + "(including returning to gameplay). Switch to Chinese manually with the IME hotkey.");

        AlphaModeText = configuration.get("ModeText",
                "AlphaMode",
                "\u82f1\u6587", // 英文
                "Text to display when in Alpha mode");

        NativeModeText = configuration.get("ModeText",
                "NativeMode",
                "\u4e2d\u6587", // 中文
                "Text to display when in Native mode");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }
}
