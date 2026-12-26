package snippets;

import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

/**
 * Trap 7: entity queried with the legacy Hibernate Criteria API.
 *
 * @author Ignacio Rodriguez Caro
 */
@Entity
@Table(name = "t07_product")
public class T07Product {

    @Id
    private Long id;

    private String name;

    /** Hibernate needs a constructor without arguments. */
    public T07Product() {
    }

    /** Creates a product. */
    public T07Product(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    /** Returns the name. */
    public String getName() {
        return name;
    }
}
