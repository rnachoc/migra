package snippets;

import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

/** Trap 7: entity queried with the legacy Hibernate Criteria API. */
@Entity
@Table(name = "t07_product")
public class T07Product {

    @Id
    private Long id;

    private String name;

    public T07Product() {
    }

    public T07Product(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    public String getName() {
        return name;
    }
}
