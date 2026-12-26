package io.github.rnachoc.migra.core.security;

/**
 * What the owner of an API key may do.
 *
 * @author Ignacio Rodriguez Caro
 */
enum Role {
    /** May read runs and their audit log. */
    VIEWER,
    /** May also start runs. */
    OPERATOR
}
