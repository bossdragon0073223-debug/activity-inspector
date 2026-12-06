package com.activityinspector.modules;

import com.activityinspector.gui.InspectorScreen;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;

/** Bind a key to this module: pressing it opens the Activity Inspector panel. */
public class InspectorMenu extends Module {
    public InspectorMenu() {
        super(Categories.World, "inspector-menu",
            "Opens the Activity Inspector panel. Set a Bind on this module.");
    }

    @Override
    public void onActivate() {
        toggle(); // switch itself off again, so the key just acts as a button
        mc.setScreen(new InspectorScreen());
    }
}
