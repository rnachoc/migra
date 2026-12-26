package org.springframework.web.bind.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Stands for the annotation of Spring MVC with this name, so that the tests need no Spring.
 *
 * @author Ignacio Rodriguez Caro
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface RequestMapping {

    /** Paths. */
    String[] value() default {};

    /** Paths, with the other name. */
    String[] path() default {};

    /** HTTP methods. */
    RequestMethod[] method() default {};

    /** Types of the body. */
    String[] consumes() default {};
}
