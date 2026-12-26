package io.github.rnachoc.migra.core.console;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the console how this installation is configured.
 *
 * @author Ignacio Rodriguez Caro
 */
@RestController
@RequestMapping("/api/v1/settings")
class ConsoleSettingsController {

    private final ConsoleSettings settings;

    /** Spring passes the address of the git host. */
    ConsoleSettingsController(@Value("${migra.forge-url}") String forgeUrl) {
        this.settings = new ConsoleSettings(forgeUrl.isBlank() ? null : forgeUrl);
    }

    /** Returns the settings. */
    @GetMapping
    ConsoleSettings get() {
        return settings;
    }
}
