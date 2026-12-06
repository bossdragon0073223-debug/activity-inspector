package com.activityinspector;

import com.activityinspector.hud.ActivityInspectorHud;
import com.activityinspector.modules.ActivityInspector;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.modules.Modules;

public class ActivityInspectorAddon extends MeteorAddon {
    @Override
    public void onInitialize() {
        Modules.get().add(new ActivityInspector());
        Hud.get().register(ActivityInspectorHud.INFO);
    }

    @Override
    public String getPackage() {
        return "com.activityinspector";
    }
}
