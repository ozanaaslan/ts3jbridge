package com.example.starter;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscribe;
import com.github.ozanaaslan.ts3jbridge.api.event.client.PokedEvent;
import com.github.ozanaaslan.ts3jbridge.api.module.Module;
import com.github.ozanaaslan.ts3jbridge.api.settings.Setting;
import java.util.concurrent.ThreadLocalRandom;

/** Begin here. Everything you register ends by itself when the module is switched off. */
public final class StarterModule extends Module {

    private Setting<String> thanks;

    @Override
    public void onEnable() {
        thanks = settings().text("thanks", "Answer to a poke", "Thanks for the poke!"); // on the module's page in the Module Manager
        commands().add("roll", c -> 1 + ThreadLocalRandom.current().nextInt(Math.max(1, c.number(0, 6)))); // !roll 20
        events().registerListener(this);
    }

    @Subscribe
    public void onPoke(PokedEvent e) {
        show(e.fromName() + " poked you: " + e.message() + " (" + thanks.get() + ")");
    }
}
