package snippets;

import javax.script.Bindings;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;

/**
 * Trap 13: discount rules in JavaScript run by Nashorn (JEP 372).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T13Discount {

    /** There are no instances: every method is static. */
    private T13Discount() {
    }

    /** Returns the engine, or null if the JDK has none. */
    public static ScriptEngine engine() {
        return new ScriptEngineManager().getEngineByName("nashorn");
    }

    /** Evaluates a rule that uses `price`. */
    public static Object apply(String rule, double price) throws Exception {
        ScriptEngine engine = engine();
        Bindings bindings = engine.createBindings();
        bindings.put("price", price);
        return engine.eval(rule, bindings);
    }
}
