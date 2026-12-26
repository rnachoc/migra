package io.github.rnachoc.migra.core;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of core, the service that will orchestrate the migrations.
 *
 * @author Ignacio Rodriguez Caro
 */
@SpringBootApplication
public class MigraCoreApplication {

    /** Starts the application. */
    public static void main(String[] args) {
        SpringApplication.run(MigraCoreApplication.class, args);
    }
}
