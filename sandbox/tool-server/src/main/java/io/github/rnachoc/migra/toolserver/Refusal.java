package io.github.rnachoc.migra.toolserver;

/**
 * A request that the tool server does not carry out. The agent gets the reason and what to do instead.
 *
 * @author Ignacio Rodriguez Caro
 */
public class Refusal extends RuntimeException {

    private final String reason;
    private final String hint;

    /** Creates a refusal. Neither text has source code in it, because both can reach a log. */
    public Refusal(String reason, String hint) {
        super(reason);
        this.reason = reason;
        this.hint = hint;
    }

    /** Returns why the request was refused. */
    public String reason() {
        return reason;
    }

    /** Returns what the agent can do instead. */
    public String hint() {
        return hint;
    }
}
