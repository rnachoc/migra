package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreeScanner;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Collects the literals of an expression, also through variables. They are the expected values of a test.
 *
 * @author Ignacio Rodriguez Caro
 */
final class LiteralReader extends TreeScanner<Void, Void> {

    /** Matchers with a new name for the same status, most of them from Spring 7. */
    private static final Map<String, String> RENAMED = Map.of(
            "isMovedTemporarily", "isFound",
            "isUnprocessableEntity", "isUnprocessableContent",
            "isRequestEntityTooLarge", "isContentTooLarge",
            "isPayloadTooLarge", "isContentTooLarge",
            "isRequestUriTooLong", "isUriTooLong");

    private final Map<String, Integer> found;
    private final Variables variables;
    private final boolean withMatchers;
    private final Set<String> open = new HashSet<>();
    /** What the reader adds to a literal that it found through a name with several values. */
    private String changes = "";

    /** @param withMatchers also collect calls like `isOk()`, which are the expected value of a web test */
    LiteralReader(Map<String, Integer> found, Variables variables, boolean withMatchers) {
        this.found = found;
        this.variables = variables;
        this.withMatchers = withMatchers;
    }

    /** Uses a step for every part, because a variable can lead to the same long expression many times. */
    @Override
    public Void scan(Tree tree, Void unused) {
        if (tree != null) {
            variables.step();
        }
        return super.scan(tree, unused);
    }

    /** Collects a literal. */
    @Override
    public Void visitLiteral(LiteralTree literal, Void unused) {
        add(literal, "");
        return null;
    }

    /** Keeps the sign of a negative number. */
    @Override
    public Void visitUnary(UnaryTree operation, Void unused) {
        if (operation.getKind() == Tree.Kind.UNARY_MINUS && operation.getExpression() instanceof LiteralTree number) {
            add(number, "-");
            return null;
        }
        return super.visitUnary(operation, unused);
    }

    /** Goes on with the values of the variable. If it has several, each literal says so. */
    @Override
    public Void visitIdentifier(IdentifierTree identifier, Void unused) {
        String name = identifier.getName().toString();
        if (open.add(name)) {
            String outside = changes;
            changes = outside + variables.changesOf(identifier);
            scan(variables.valueOf(identifier), unused);
            scan(variables.laterValuesOf(identifier), unused);
            changes = outside;
            open.remove(name);
        }
        return null;
    }

    /** In `order.total()`, what `order` starts with is not an expected value. */
    @Override
    public Void visitMemberSelect(MemberSelectTree select, Void unused) {
        return select.getExpression() instanceof IdentifierTree ? null : super.visitMemberSelect(select, unused);
    }

    /** Goes on with the arguments of a call, and collects the name of a web matcher. */
    @Override
    public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
        String name = AssertionScanner.nameOf(call);
        if (withMatchers && name.startsWith("is")) {
            found.merge(RENAMED.getOrDefault(name, name) + "()", 1, Integer::sum);
        }
        // Not the name of the method, which can be the name of a variable too.
        if (!(call.getMethodSelect() instanceof IdentifierTree)) {
            scan(call.getMethodSelect(), unused);
        }
        return scan(call.getArguments(), unused);
    }

    /** Adds a literal as text, so that `1` and `1L` are the same. */
    private void add(LiteralTree literal, String sign) {
        // `assertEquals(true, x)` and `assertTrue(x)` are the same, so booleans are tracked in the tally.
        if (literal.getValue() == null || literal.getValue() instanceof Boolean) {
            return;
        }
        // The migration moves this namespace, in strings too.
        String value = literal.getValue().toString().replace("javax.", "jakarta.");
        found.merge(sign + value + changes, 1, Integer::sum);
    }
}
