package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.util.TreeScanner;
import java.util.List;
import java.util.Set;

/**
 * Counts the catch blocks that hide an exception, and the jumps out of finally blocks, which do the same.
 *
 * @author Ignacio Rodriguez Caro
 */
final class SwallowScanner extends TreeScanner<Void, Void> {

    private static final Set<String> CLASSES_WITH_FAIL = Set.of("Assertions", "Assert");

    private final boolean inTests;
    private int swallowed;

    /** @param inTests whether `fail(...)` is the one of a test library */
    SwallowScanner(boolean inTests) {
        this.inTests = inTests;
    }

    /** Returns how many places hide an exception. */
    int swallowed() {
        return swallowed;
    }

    /** Counts a catch block that does not pass the exception on. */
    @Override
    public Void visitCatch(CatchTree handler, Void unused) {
        if (!passesOn(handler, inTests)) {
            swallowed++;
        }
        return super.visitCatch(handler, unused);
    }

    /** Counts a finally block that can be left early, which drops the exception. */
    @Override
    public Void visitTry(TryTree statement, Void unused) {
        if (statement.getFinallyBlock() != null && ExitScanner.canLeave(statement.getFinallyBlock())) {
            swallowed++;
        }
        return super.visitTry(statement, unused);
    }

    /** Says whether a test can go on after an exception in this `try`, so that nothing in it is sure to run. */
    static boolean hidesExceptions(TryTree statement) {
        return hidesFailures(statement) || statement.getCatches().stream().anyMatch(handler -> !passesOn(handler, true));
    }

    /** Says whether a test can go on after a failed assertion in this `try`. */
    static boolean hidesFailures(TryTree statement) {
        return statement.getFinallyBlock() != null && ExitScanner.canLeave(statement.getFinallyBlock())
                || statement.getCatches().stream().anyMatch(handler -> catchesFailures(handler) && !passesOn(handler, true));
    }

    /** Says whether a catch block gets the `AssertionError` of a failed assertion, by the names of its types. */
    private static boolean catchesFailures(CatchTree handler) {
        Tree type = handler.getParameter().getType();
        List<? extends Tree> types = type instanceof UnionTypeTree union ? union.getTypeAlternatives() : List.of(type);
        return types.stream()
                .map(AssertionScanner::simpleName)
                .anyMatch(name -> name.equals("Throwable") || name.contains("Error") || name.contains("Fail"));
    }

    /**
     * Says whether a catch block always ends with a throw or a failed test, or keeps the interruption of a thread.
     *
     * @param inTests whether `fail(...)` is the one of a test library
     */
    private static boolean passesOn(CatchTree handler, boolean inTests) {
        List<? extends StatementTree> statements = handler.getBlock().getStatements();
        if (statements.isEmpty()) {
            return false;
        }
        boolean interrupted = handler.getParameter().getType() != null
                && AssertionScanner.simpleName(handler.getParameter().getType()).equals("InterruptedException");
        if (interrupted && statements.stream().anyMatch(SwallowScanner::interruptsAgain)) {
            return true;
        }
        StatementTree last = statements.getLast();
        return !ExitScanner.canLeave(handler.getBlock()) && (last instanceof ThrowTree || inTests && failsTheTest(last));
    }

    /** Says whether a statement sets the interrupted flag of the thread again. */
    private static boolean interruptsAgain(StatementTree statement) {
        return statement.toString().replaceAll("\\s", "").equals("Thread.currentThread().interrupt();");
    }

    /** Says whether a statement is a call to `fail`. */
    private static boolean failsTheTest(StatementTree statement) {
        if (!(statement instanceof ExpressionStatementTree expression
                && expression.getExpression() instanceof MethodInvocationTree call
                && AssertionScanner.nameOf(call).equals("fail"))) {
            return false;
        }
        return call.getMethodSelect() instanceof IdentifierTree
                || call.getMethodSelect() instanceof MemberSelectTree select
                        && CLASSES_WITH_FAIL.contains(AssertionScanner.simpleName(select.getExpression()));
    }
}
