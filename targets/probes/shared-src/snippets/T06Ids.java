package snippets;

import org.hibernate.Session;
import org.hibernate.SessionFactory;

/**
 * Trap 6: persists customers and returns their generated identifiers.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T06Ids {

    /** There are no instances: every method is static. */
    private T06Ids() {
    }

    /** Saves one customer per name, in one transaction. */
    public static long[] persist(SessionFactory sf, String... names) {
        long[] ids = new long[names.length];
        Session session = sf.openSession();
        try {
            session.beginTransaction();
            for (int i = 0; i < names.length; i++) {
                T06Customer customer = new T06Customer();
                customer.setName(names[i]);
                session.persist(customer);
                session.flush();
                ids[i] = customer.getId();
            }
            session.getTransaction().commit();
        } finally {
            session.close();
        }
        return ids;
    }
}
