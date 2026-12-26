package io.github.rnachoc.migra.shadow;

import io.github.rnachoc.migra.verifier.traffic.Answer;

/**
 * A request that the old version answered and the new one still has to answer.
 *
 * @param expected  what the old version answered
 * @param uncertain whether it overlapped with a write, so that another answer may be right too
 * @author Ignacio Rodriguez Caro
 */
record Mirrored(Call call, Answer expected, boolean uncertain) {

    /** Returns about how many bytes it needs in memory. */
    long size() {
        String text = expected.body().text();
        return call.body().length + (text == null ? expected.body().base64().length() : text.length()) + 1024L;
    }
}
