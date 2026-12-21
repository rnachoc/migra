package probe;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** Connection to the throwaway PostgreSQL container started by `make test-probes`. Each side uses its own schema. */
final class Pg {

    static final String SCHEMA = "modern";

    private Pg() {
    }

    static String url() {
        return env("PROBE_DB_URL") + "?currentSchema=" + SCHEMA;
    }

    static String user() {
        return env("PROBE_DB_USER");
    }

    static String password() {
        return env("PROBE_DB_PASSWORD");
    }

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(url(), user(), password());
    }

    /** Drops and recreates the schema, then runs the given statements. */
    static void reset(String... statements) throws SQLException {
        Connection c = DriverManager.getConnection(env("PROBE_DB_URL"), user(), password());
        try {
            Statement s = c.createStatement();
            s.execute("drop schema if exists " + SCHEMA + " cascade");
            s.execute("create schema " + SCHEMA);
            s.execute("set search_path to " + SCHEMA);
            for (String sql : statements) {
                s.execute(sql);
            }
        } finally {
            c.close();
        }
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException(name + " is not set; run the probes through make test-probes");
        }
        return value;
    }
}
