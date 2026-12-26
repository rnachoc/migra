package io.github.rnachoc.migra.rewrite.plan;

/**
 * Compares versions by their numbers. That is enough to tell release lines apart: {@code 4.3.30.RELEASE} is older than
 * {@code 5.3}.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Versions {

    /** Not meant to be created. */
    private Versions() {
    }

    /** Says whether a version is older than another one. A part that is not a number counts as 0. */
    static boolean older(String version, String than) {
        String[] left = version.split("[.-]");
        String[] right = than.split("[.-]");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int difference = Integer.compare(number(left, i), number(right, i));
            if (difference != 0) {
                return difference < 0;
            }
        }
        return false;
    }

    /** Returns one part of a version as a number. */
    private static int number(String[] parts, int index) {
        return index < parts.length && parts[index].matches("\\d{1,9}") ? Integer.parseInt(parts[index]) : 0;
    }
}
