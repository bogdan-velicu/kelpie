package io.github.bogdanvelicu.kelpie;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Kelpie implements ClientModInitializer {
    public static final String MOD_ID = "kelpie";
    public static final Logger LOGGER = LoggerFactory.getLogger("Kelpie");

    @Override
    public void onInitializeClient() {
        LOGGER.info("Kelpie initialized.");
    }
}
