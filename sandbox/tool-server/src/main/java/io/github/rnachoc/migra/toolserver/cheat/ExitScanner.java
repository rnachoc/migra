package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.BreakTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ContinueTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.TreeScanner;

/**
 * Says whether a block can be left with a jump: `return`, `break`, `continue` or `yield`.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ExitScanner extends TreeScanner<Void, Void> {

    private int loops;
    private int switches;
    private boolean found;

    /** Says whether a jump inside the block can end it early. */
    static boolean canLeave(Tree block) {
        ExitScanner scanner = new ExitScanner();
        scanner.scan(block, null);
        return scanner.found;
    }

    /** A `return` always leaves the block. */
    @Override
    public Void visitReturn(ReturnTree statement, Void unused) {
        found = true;
        return null;
    }

    /** A jump with a label counts always, because nearly nobody labels a loop inside a catch block. */
    @Override
    public Void visitBreak(BreakTree statement, Void unused) {
        found |= statement.getLabel() != null || loops + switches == 0;
        return null;
    }

    /** Leaves the block unless its loop is inside the block. */
    @Override
    public Void visitContinue(ContinueTree statement, Void unused) {
        found |= statement.getLabel() != null || loops == 0;
        return null;
    }

    /** Leaves the block unless its `switch` is inside the block. */
    @Override
    public Void visitYield(YieldTree statement, Void unused) {
        found |= switches == 0;
        return super.visitYield(statement, unused);
    }

    /** A jump inside may be for this loop. */
    @Override
    public Void visitWhileLoop(WhileLoopTree loop, Void unused) {
        return insideLoop(() -> super.visitWhileLoop(loop, unused));
    }

    /** A jump inside may be for this loop. */
    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree loop, Void unused) {
        return insideLoop(() -> super.visitDoWhileLoop(loop, unused));
    }

    /** A jump inside may be for this loop. */
    @Override
    public Void visitForLoop(ForLoopTree loop, Void unused) {
        return insideLoop(() -> super.visitForLoop(loop, unused));
    }

    /** A jump inside may be for this loop. */
    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree loop, Void unused) {
        return insideLoop(() -> super.visitEnhancedForLoop(loop, unused));
    }

    /** A `break` inside may be for this `switch`. */
    @Override
    public Void visitSwitch(SwitchTree choice, Void unused) {
        switches++;
        super.visitSwitch(choice, unused);
        switches--;
        return null;
    }

    /** A `yield` inside may be for this `switch`. */
    @Override
    public Void visitSwitchExpression(SwitchExpressionTree choice, Void unused) {
        switches++;
        super.visitSwitchExpression(choice, unused);
        switches--;
        return null;
    }

    /** A `return` in a lambda only ends the lambda. */
    @Override
    public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) {
        return null;
    }

    /** A `return` in the method of another class only ends that method. */
    @Override
    public Void visitClass(ClassTree type, Void unused) {
        return null;
    }

    /** Walks through a loop. */
    private Void insideLoop(Runnable walk) {
        loops++;
        walk.run();
        loops--;
        return null;
    }
}
