package snippets;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;
import org.hibernate.annotations.Type;

/** Trap 8: boolean stored as 'Y' or 'N' in a char(1) column. */
@Entity
@Table(name = "t08_flag")
public class T08Flag {

    @Id
    private Long id;

    @Type(type = "yes_no")
    @Column(name = "active")
    private boolean active;

    public T08Flag() {
    }

    public T08Flag(Long id, boolean active) {
        this.id = id;
        this.active = active;
    }

    public boolean isActive() {
        return active;
    }
}
