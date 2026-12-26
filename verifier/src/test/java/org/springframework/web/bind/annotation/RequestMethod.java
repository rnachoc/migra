package org.springframework.web.bind.annotation;

/**
 * Stands for the HTTP methods of Spring MVC, so that the tests need no Spring.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum RequestMethod {
    /** Reads. */
    GET,
    /** Creates. */
    POST,
    /** Changes. */
    PUT
}
