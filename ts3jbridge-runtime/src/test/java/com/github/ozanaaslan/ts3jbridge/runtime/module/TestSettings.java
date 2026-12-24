package com.github.ozanaaslan.ts3jbridge.runtime.module;

import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.nio.file.Path;

/** Settings without a module, also for tests of the manager. */
public final class TestSettings {

    private TestSettings() {}

    public static SettingsImpl in(Path folder) {
        Logger logger = RuntimeLog.inMemoryForTests().logger("t");
        return new SettingsImpl(new JsonStore(folder.resolve("settings.json"), logger), new TimersImpl("t", TestSettings.class.getClassLoader(), logger), com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog.inMemoryForTests().logger("t"));
    }
}
