package snippets;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;

/** Builds a Hibernate SessionFactory with the plain Configuration API (present in Hibernate 5.2 and 7.4). */
public final class Db {

    private Db() {
    }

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
