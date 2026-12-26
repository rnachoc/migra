package snippets;

import java.util.List;
import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Restrictions;

/**
 * Trap 7: legacy org.hibernate.Criteria query (deprecated in 5.x, removed in 6.0).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T07Criteria {

    /** There are no instances: every method is static. */
    private T07Criteria() {
    }

    /** Returns the products whose name starts with the prefix, sorted by name. */
    @SuppressWarnings({"unchecked", "deprecation"})
    public static List<T07Product> byPrefix(Session session, String prefix) {
        Criteria criteria = session.createCriteria(T07Product.class)
                .add(Restrictions.like("name", prefix + "%"))
                .addOrder(Order.asc("name"));
        return criteria.list();
    }
}
