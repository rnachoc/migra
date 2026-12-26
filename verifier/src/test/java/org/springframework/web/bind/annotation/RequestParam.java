package org.springframework.web.bind.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Stands for the annotation of Spring MVC with this name, so that the tests need no Spring.
 *
 * @author Ignacio Rodriguez Caro
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface RequestParam {

    /** Name. */
    String value() default "";

    /** Whether it has to be there. */
    boolean required() default true;

    /** Value when it is not there. */
    String defaultValue() default "";
}
