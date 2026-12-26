package snippets;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;

/**
 * Builds a Hibernate SessionFactory with the plain Configuration API (present in Hibernate 5.2 and 7.4).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Db {

    /** There are no instances: every method is static. */
    private Db() {
    }

    /** Connects to PostgreSQL. `ddl` says whether Hibernate creates the tables. */
    public static SessionFactory sessionFactory(String url, String user, String password, String ddl,
            Class<?>... entities) {
        Configuration cfg = new Configuration();
        cfg.setProperty("hibernate.connection.driver_class", "org.postgresql.Driver");
        cfg.setProperty("hibernate.connection.url", url);
        cfg.setProperty("hibernate.connection.username", user);
        cfg.setProperty("hibernate.connection.password", password);
        cfg.setProperty("hibernate.hbm2ddl.auto", ddl);
        for (Class<?> entity : entities) {
            cfg.addAnnotatedClass(entity);
        }
        return cfg.buildSessionFactory();
    }
}
