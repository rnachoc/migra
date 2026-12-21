package snippets;

import java.util.List;
import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.criterion.Order;
import org.hibernate.criterion.Restrictions;

/** Trap 7: legacy org.hibernate.Criteria query (deprecated in 5.x, removed in 6.0). */
public final class T07Criteria {

    private T07Criteria() {
    }

    @SuppressWarnings({"unchecked", "deprecation"})
    public static List<T07Product> byPrefix(Session session, String prefix) {
        Criteria criteria = session.createCriteria(T07Product.class)
                .add(Restrictions.like("name", prefix + "%"))
                .addOrder(Order.asc("name"));
        return criteria.list();
    }
}
