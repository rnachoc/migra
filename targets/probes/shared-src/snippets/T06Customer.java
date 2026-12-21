package snippets;

import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;

/** Trap 6: identifier generated with strategy AUTO and no explicit generator. */
@Entity
@Table(name = "t06_customer")
public class T06Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    private String name;

    public Long getId() {
        return id;
    }

    public void setName(String name) {
        this.name = name;
    }
}
