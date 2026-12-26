package probe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileInputStream;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Traps 3, 6, 8 on Hibernate 7.4 against PostgreSQL, after the mechanical javax to jakarta rewrite.
 *
 * @author Ignacio Rodriguez Caro
 */
class DataTrapsTest {

    /** Undoes what {@link #sessionFactory} does to the thread. */
    @AfterEach
    void restoreContextClassLoader() {
        Thread.currentThread().setContextClassLoader(DataTrapsTest.class.getClassLoader());
    }

    /** Opens a session factory for an entity that was compiled in this test. */
    private static SessionFactory sessionFactory(Snippets.Result r, String ddl, String entity) throws Exception {
        // Hibernate loads entity classes through the thread context class loader.
        Thread.currentThread().setContextClassLoader(r.loader());
        Class<?> db = r.load("Db");
        return (SessionFactory) db.getMethod("sessionFactory", String.class, String.class, String.class, String.class,
                Class[].class).invoke(null, Pg.url(), Pg.user(), Pg.password(), ddl, new Class<?>[] {r.load(entity)});
    }

    /** The code compiles, and fails when it looks for the class. */
    @Test
    void trap03_javaxClassNameFromConfigNoLongerResolves() throws Exception {
        Properties config = new Properties();
        try (InputStream in = new FileInputStream(System.getProperty("shared.src") + "/snippets/t03-audit.properties")) {
            config.load(in);
        }
        Snippets.Result r = Snippets.compile(Snippets.JAKARTA, "T03JavaxByName");
        assertTrue(r.ok(), r::toString);
        Exception e = assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> r.load("T03JavaxByName").getMethod("auditAnnotation", Properties.class).invoke(null, config));
        assertTrue(e.getCause() instanceof ClassNotFoundException);
    }

    /** The ids are the same at first, but the sequence has another name and another increment. */
    @Test
    void trap06_autoIdsUseOneSequencePerEntityWithIncrementFifty() throws Exception {
        Pg.reset();
        Snippets.Result r = Snippets.compile(Snippets.JAKARTA, "Db", "T06Customer", "T06Ids");
        assertTrue(r.ok(), r::toString);
        try (SessionFactory sf = sessionFactory(r, "create", "T06Customer")) {
            long[] ids = (long[]) r.load("T06Ids").getMethod("persist", SessionFactory.class, String[].class)
                    .invoke(null, sf, new String[] {"a", "b", "c"});
            assertArrayEquals(new long[] {1, 2, 3}, ids);
        }
        assertEquals("[t06_customer_seq:50]", sequences().toString());
    }

    /** `@Type` no longer takes the name of a type. */
    @Test
    void trap08_yesNoMappingNoLongerCompiles() throws Exception {
        Snippets.Result r = Snippets.compile(Snippets.JAKARTA, "T08Flag");
        assertFalse(r.ok());
        assertTrue(r.toString().contains("cannot find symbol"), r::toString);
        assertTrue(r.toString().contains("method type()"), r::toString);
    }

    /** Without the annotation the code reads old rows, and fails when it writes a new one. */
    @Test
    void trap08_naiveBooleanMappingBreaksTheExistingColumn() throws Exception {
        Pg.reset("create table t08_flag (id bigint primary key, active char(1) not null)",
                "insert into t08_flag values (1, 'N')");
        Snippets.Result r = Snippets.compile(s -> Snippets.DROP_YES_NO.apply(Snippets.JAKARTA.apply(s)), "Db", "T08Flag");
        assertTrue(r.ok(), r::toString);
        Class<?> flag = r.load("T08Flag");
        try (SessionFactory sf = sessionFactory(r, "none", "T08Flag"); Session session = sf.openSession()) {
            Object row = session.find(flag, 1L);
            assertFalse((Boolean) flag.getMethod("isActive").invoke(row));
            session.beginTransaction();
            session.persist(flag.getConstructor(Long.class, boolean.class).newInstance(2L, true));
            Exception e = assertThrows(Exception.class, () -> session.getTransaction().commit());
            assertTrue(String.valueOf(rootCause(e).getMessage()).contains("value too long for type character(1)"),
                    () -> String.valueOf(rootCause(e)));
        }
    }

    /** Follows the causes to the last one. */
    private static Throwable rootCause(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t;
    }

    /** Returns the sequences of the schema, as `name:increment`. */
    static List<String> sequences() throws Exception {
        try (Connection c = Pg.connect()) {
            ResultSet rs = c.createStatement().executeQuery("select sequence_name, increment from "
                    + "information_schema.sequences where sequence_schema = '" + Pg.SCHEMA + "' order by 1");
            List<String> out = new ArrayList<>();
            while (rs.next()) {
                out.add(rs.getString(1) + ":" + rs.getString(2));
            }
            return out;
        }
    }
}
