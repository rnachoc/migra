package probe;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.FileInputStream;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.Test;
import snippets.Db;
import snippets.T03JavaxByName;
import snippets.T06Customer;
import snippets.T06Ids;
import snippets.T07Criteria;
import snippets.T07Product;
import snippets.T08Flag;

/**
 * Traps 3, 6, 7, 8 on Hibernate 5.2 against PostgreSQL.
 *
 * @author Ignacio Rodriguez Caro
 */
public class DataTrapsTest {

    /** The class name in the properties file is right on JDK 8. */
    @Test
    public void trap03_javaxClassNameFromConfigResolves() throws Exception {
        Properties config = new Properties();
        InputStream in = new FileInputStream(System.getProperty("shared.src") + "/snippets/t03-audit.properties");
        try {
            config.load(in);
        } finally {
            in.close();
        }
        assertEquals("javax.persistence.Entity", T03JavaxByName.auditAnnotation(config).getName());
    }

    /** Hibernate creates `hibernate_sequence` and uses it for every entity. */
    @Test
    public void trap06_autoIdsUseOneSharedSequenceWithIncrementOne() throws Exception {
        Pg.reset();
        SessionFactory sf = Db.sessionFactory(Pg.url(), Pg.user(), Pg.password(), "create", T06Customer.class);
        try {
            assertArrayEquals(new long[] {1, 2, 3}, T06Ids.persist(sf, "a", "b", "c"));
        } finally {
            sf.close();
        }
        assertEquals("[hibernate_sequence:1]", sequences().toString());
    }

    /** The old Criteria API filters and sorts. */
    @Test
    public void trap07_criteriaQueryRuns() throws Exception {
        Pg.reset("create table t07_product (id bigint primary key, name varchar(40))",
                "insert into t07_product values (1, 'Aceite'), (2, 'Arroz'), (3, 'Harina')");
        SessionFactory sf = Db.sessionFactory(Pg.url(), Pg.user(), Pg.password(), "none", T07Product.class);
        try {
            Session session = sf.openSession();
            try {
                List<String> names = new ArrayList<String>();
                for (T07Product p : T07Criteria.byPrefix(session, "A")) {
                    names.add(p.getName());
                }
                assertEquals("[Aceite, Arroz]", names.toString());
            } finally {
                session.close();
            }
        } finally {
            sf.close();
        }
    }

    /** Reads a row that was there and writes a new one, both as a letter. */
    @Test
    public void trap08_yesNoColumnReadsAndWritesYAndN() throws Exception {
        Pg.reset("create table t08_flag (id bigint primary key, active char(1) not null)",
                "insert into t08_flag values (1, 'N')");
        SessionFactory sf = Db.sessionFactory(Pg.url(), Pg.user(), Pg.password(), "none", T08Flag.class);
        try {
            Session session = sf.openSession();
            try {
                assertFalse(session.get(T08Flag.class, 1L).isActive());
                session.beginTransaction();
                session.persist(new T08Flag(2L, true));
                session.getTransaction().commit();
            } finally {
                session.close();
            }
        } finally {
            sf.close();
        }
        assertEquals("Y", storedFlag(2));
    }

    /** Returns the value of the column as the database has it. */
    static String storedFlag(long id) throws Exception {
        Connection c = Pg.connect();
        try {
            ResultSet rs = c.createStatement().executeQuery("select active from t08_flag where id = " + id);
            rs.next();
            return rs.getString(1);
        } finally {
            c.close();
        }
    }

    /** Returns the sequences of the schema, as `name:increment`. */
    static List<String> sequences() throws Exception {
        Connection c = Pg.connect();
        try {
            ResultSet rs = c.createStatement().executeQuery("select sequence_name, increment from "
                    + "information_schema.sequences where sequence_schema = '" + Pg.SCHEMA + "' order by 1");
            List<String> out = new ArrayList<String>();
            while (rs.next()) {
                out.add(rs.getString(1) + ":" + rs.getString(2));
            }
            return out;
        } finally {
            c.close();
        }
    }
}
