package snippets;

import javax.script.Bindings;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;

/** Trap 13: discount rules in JavaScript run by Nashorn (JEP 372). */
public final class T13Discount {

    private T13Discount() {
    }

    public static ScriptEngine engine() {
        return new ScriptEngineManager().getEngineByName("nashorn");
    }

    public static Object apply(String rule, double price) throws Exception {
        ScriptEngine engine = engine();
        Bindings bindings = engine.createBindings();
        bindings.put("price", price);
        return engine.eval(rule, bindings);
    }
}
