package io.github.rnachoc.migra.observer.sample;

import java.math.BigDecimal;
import java.util.Date;

/**
 * An object with properties, as the ones that a legacy application has.
 *
 * @author Ignacio Rodriguez Caro
 */
public class Item {

    private Long id;
    private String code;
    private BigDecimal price;
    private boolean active;
    private Date since;

    /** Returns the identifier. */
    public Long getId() {
        return id;
    }

    /** Changes the identifier. */
    public void setId(Long id) {
        this.id = id;
    }

    /** Returns the code. */
    public String getCode() {
        return code;
    }

    /** Changes the code. */
    public void setCode(String code) {
        this.code = code;
    }

    /** Returns the price. */
    public BigDecimal getPrice() {
        return price;
    }

    /** Changes the price. */
    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    /** Says whether the item is active. */
    public boolean isActive() {
        return active;
    }

    /** Changes whether the item is active. */
    public void setActive(boolean active) {
        this.active = active;
    }

    /** Returns the date. */
    public Date getSince() {
        return since;
    }

    /** Changes the date. */
    public void setSince(Date since) {
        this.since = since;
    }

    /** Compares by code. */
    @Override
    public boolean equals(Object other) {
        return other instanceof Item && String.valueOf(code).equals(String.valueOf(((Item) other).code));
    }

    /** Uses the code. */
    @Override
    public int hashCode() {
        return String.valueOf(code).hashCode();
    }
}
