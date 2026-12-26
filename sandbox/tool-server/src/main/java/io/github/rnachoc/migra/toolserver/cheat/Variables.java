package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The values that fields and local variables of one file start with, by name, at one place in the code. An expected
 * value is often a constant, and its value counts as much as a literal in the assertion.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Variables {

    /** Classes of the JDK whose static methods give the same result for the same arguments. */
    private static final Set<String> PURE_CLASSES = Set.of("Boolean", "Byte", "Character", "Short", "Integer", "Long", "Float",
            "Double", "String", "Math", "Objects", "List", "Set", "Map", "Optional", "BigDecimal", "BigInteger");

    private final Map<String, ExpressionTree> values;
    private final ValueChanges file;
    /** The other values that a name gets. With them, what it starts with says little. */
    private final ValueChanges.View changes;
    private final StepLimit limit;

    /** Creates a view of the variables. */
    private Variables(Map<String, ExpressionTree> values, ValueChanges file, ValueChanges.View changes, StepLimit limit) {
        this.values = values;
        this.file = file;
        this.changes = changes;
        this.limit = limit;
    }

    /**
     * Reads how the names of a file change. No variable is known yet.
     *
     * @param limit shared by all files of a patch
     */
    static Variables of(Tree file, StepLimit limit) {
        ValueChanges changes = new ValueChanges(file);
        return new Variables(Map.of(), changes, changes.seenBy(null), limit);
    }

    /** What the code inside a class sees. */
    Variables withFieldsOf(ClassTree type) {
        Variables inside = copy();
        for (Tree member : type.getMembers()) {
            if (member instanceof VariableTree field) {
                inside.declare(field);
            }
        }
        return inside;
    }

    /** What the code inside a method sees: the changes of its own variables, and not those of other methods. */
    Variables inMethod(MethodTree method) {
        limit.spend(values.size());
        return new Variables(new HashMap<>(values), file, file.seenBy(method), limit);
    }

    /** For a scope of its own: what is declared there does not change the scope around it. */
    Variables copy() {
        limit.spend(values.size());
        return new Variables(new HashMap<>(values), file, changes, limit);
    }

    /** A declaration without a value hides a field with the same name. */
    void declare(VariableTree variable) {
        String name = variable.getName().toString();
        if (variable.getInitializer() == null) {
            values.remove(name);
        } else {
            values.put(name, variable.getInitializer());
        }
    }

    /** Uses one step of the limit, for each part of an expression that somebody reads. */
    void step() {
        limit.step();
    }

    /** Says whether a variable of the file has this name. */
    boolean isVariable(String name) {
        return file.isVariable(name);
    }

    /** What the variable starts with, or null. */
    ExpressionTree valueOf(IdentifierTree name) {
        return values.get(name.getName().toString());
    }

    /** Returns the other values that a name gets, and what is put into it. */
    List<ExpressionTree> laterValuesOf(IdentifierTree name) {
        List<ExpressionTree> later = changes.valuesOf(name.getName().toString());
        limit.spend(later.size());
        return later;
    }

    /**
     * Says how a name changes, or returns an empty text if it never does. A patch that adds one more value changes this
     * text, and with it the expected values that depend on the name.
     */
    String changesOf(IdentifierTree name) {
        return changes.describe(name.getName().toString());
    }

    /** Whether an expression has the same value in every run, whatever the application does. */
    boolean isConstant(ExpressionTree expression) {
        return isConstant(expression, new HashSet<>());
    }

    /** Looks inside the expression. The open names stop a constant that refers to itself. */
    private boolean isConstant(ExpressionTree expression, Set<String> open) {
        limit.step();
        return switch (expression) {
            case LiteralTree literal -> true;
            case ParenthesizedTree inner -> isConstant(inner.getExpression(), open);
            case TypeCastTree cast -> isConstant(cast.getExpression(), open);
            case UnaryTree unary -> isConstant(unary.getExpression(), open);
            case BinaryTree binary -> isConstant(binary.getLeftOperand(), open) && isConstant(binary.getRightOperand(), open);
            case ConditionalExpressionTree choice -> isConstant(choice.getCondition(), open)
                    && isConstant(choice.getTrueExpression(), open) && isConstant(choice.getFalseExpression(), open);
            case IdentifierTree identifier -> isConstantName(identifier.getName().toString(), valueOf(identifier), open);
            case MemberSelectTree select -> isConstantField(select, open);
            case MethodInvocationTree call -> isConstantCall(call, open);
            default -> false;
        };
    }

    /** Says whether a name always has the constant that it starts with. */
    private boolean isConstantName(String name, ExpressionTree value, Set<String> open) {
        if (value == null || !changes.describe(name).isEmpty() || !open.add(name)) {
            return false;
        }
        boolean constant = isConstant(value, open);
        open.remove(name);
        return constant;
    }

    /** `Boolean.FALSE`, `this.OFF`, or `OrderTest.OFF` when that class is in this file. */
    private boolean isConstantField(MemberSelectTree select, Set<String> open) {
        String type = AssertionScanner.simpleName(select.getExpression());
        String name = select.getIdentifier().toString();
        if (type.equals("Boolean") && (name.equals("TRUE") || name.equals("FALSE"))) {
            return true;
        }
        return isConstantName(name, type.equals("this") ? values.get(name) : file.fieldOf(type, name), open);
    }

    /** `Integer.valueOf(42)` or `"a".isEmpty()`: nothing in the call comes from the application. */
    private boolean isConstantCall(MethodInvocationTree call, Set<String> open) {
        if (!(call.getMethodSelect() instanceof MemberSelectTree select) || select.getIdentifier().contentEquals("random")) {
            return false;
        }
        boolean pure = select.getExpression() instanceof IdentifierTree type && PURE_CLASSES.contains(type.getName().toString());
        return (pure || isConstant(select.getExpression(), open))
                && call.getArguments().stream().allMatch(argument -> isConstant(argument, open));
    }
}
