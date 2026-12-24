package com.github.ozanaaslan.ts3jbridge.js;

import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import java.nio.file.Files;
import java.nio.file.Path;

/** The Java side of a {@code .js} module: to the module manager a script is a normal module with this main class. */
public final class JsModule extends Module {

    private ScriptEngine engine;

    @Override
    public void onEnable() throws Exception {
        Path file = context().modules().find(descriptor().id()).orElseThrow().file();
        engine = new ScriptEngine(context(), file.getFileName().toString());
        engine.start(Files.readString(file));
    }

    @Override
    public void onDisable() {
        if (engine != null) {
            engine.stop();
        }
    }
}
