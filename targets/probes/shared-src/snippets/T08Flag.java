package snippets;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;
import org.hibernate.annotations.Type;

/**
 * Trap 8: boolean stored as 'Y' or 'N' in a char(1) column.
 *
 * @author Ignacio Rodriguez Caro
 */
@Entity
@Table(name = "t08_flag")
public class T08Flag {

    @Id
    private Long id;

    @Type(type = "yes_no")
    @Column(name = "active")
    private boolean active;

    /** Hibernate needs a constructor without arguments. */
    public T08Flag() {
    }

    /** Creates a flag. */
    public T08Flag(Long id, boolean active) {
        this.id = id;
        this.active = active;
    }

    /** Returns the value. */
    public boolean isActive() {
        return active;
    }
}
