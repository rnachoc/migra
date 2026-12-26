package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.AssertTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LabeledStatementTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.TreeScanner;
import io.github.rnachoc.migra.toolserver.cheat.MethodFacts.HelperCall;
import io.github.rnachoc.migra.toolserver.cheat.MethodFacts.Mode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walks the body of one method and adds up its assertions and the ways it can stop early.
 *
 * @author Ignacio Rodriguez Caro
 */
final class AssertionScanner extends TreeScanner<Void, Void> {

    private static final String TRUE = "true";
    private static final String FALSE = "false";

    private final Map<String, Integer> expectations;
    private final Map<Risk, Integer> risks;
    private final Set<String> ownMethods;
    private final Set<Tree> lambdasThatRun = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Tree> lambdasThatMustFail = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Tree> lambdasThatCheckSoftly = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Tree> callsWithAnother = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Soft assertions that no `assertAll()` has checked yet, by the text of the object that they are called on. */
    private final Map<String, Integer> openSoftly = new HashMap<>();
    private final List<HelperCall> helperCalls = new ArrayList<>();
    private Variables variables;
    private Tally tally = Tally.NONE;
    private int conditions;
    private int expectedFailures;
    /** How many `try` statements around this place hide a failed assertion. */
    private int hidden;
    private int innerBodies;
    private int assumptions;
    private int returns;
    private boolean canThrow;

    /**
     * @param expectations receives the literals that the assertions use
     * @param risks receives what a patch must not add
     * @param variables what the method sees. This object changes a copy only.
     * @param ownMethods the methods of the same class, as `name/parameters`
     */
    AssertionScanner(Map<String, Integer> expectations, Map<Risk, Integer> risks, Variables variables, Set<String> ownMethods) {
        this.expectations = expectations;
        this.risks = risks;
        this.variables = variables.copy();
        this.ownMethods = ownMethods;
    }

    /** Returns the sum of the assertions that the method has itself. */
    Tally tally() {
        return tally;
    }

    /** Returns the calls to methods that may be helpers of the class. */
    List<HelperCall> helperCalls() {
        return List.copyOf(helperCalls);
    }

    /** Returns how many calls or exceptions can end the test without a failure. */
    int assumptions() {
        return assumptions;
    }

    /** Returns the number of `return` statements, without those of lambdas and inner classes. */
    int returns() {
        return returns;
    }

    /** Returns how many soft assertions the method leaves without an `assertAll()`. */
    int openSoftAssertions() {
        return openSoftly.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Says whether the method has a `throw`, so that it can fail without an assertion. */
    boolean canThrow() {
        return canThrow;
    }

    /** Decides what a call is: a helper, a link of an `assertThat` chain, an assertion or an assumption. */
    @Override
    public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
        String name = nameOf(call);
        List<? extends ExpressionTree> arguments = call.getArguments();
        boolean own = isOnThis(call) && ownMethods.contains(name + "/" + arguments.size());
        MethodInvocationTree chain = own ? null : startOfChain(call);
        if (receiverOf(call) instanceof MethodInvocationTree before && !TestVocabulary.isNeverVerified(name)) {
            callsWithAnother.add(before);
        }
        if (own) {
            // Before the vocabulary: `assertOrder(order)` is as good as what this class wrote in it.
            addHelperCall(name, arguments.size());
            readExpectations(name, arguments);
        } else if (chain == call) {
            // assertThat(actual) alone checks nothing.
            noteSoftAssertion(call);
        } else if (chain != null) {
            readExpectations(name, arguments);
            if (TestVocabulary.loosens(name)) {
                note(Risk.LOOSE_COMPARISON, 1);
            }
            if (!TestVocabulary.isNeutral(name) && !isTrivialLink(chain, arguments)) {
                count(name, chain.getArguments(), arguments);
            }
        } else if (TestVocabulary.isAssertion(name)) {
            readExpectations(name, arguments);
            readSpecialAssertion(name, call);
            if (!TestVocabulary.onlyGroups(name) && !isTrivial(name, arguments)) {
                count(name, arguments, arguments);
            }
        } else if (TestVocabulary.isAssumption(name, true) || name.equals("abort") && isAssumption(call)) {
            assumptions++;
        } else if (isOnThis(call)) {
            // Perhaps a method of a superclass or of the class around this one.
            addHelperCall(name, arguments.size());
        }
        if (TestVocabulary.runsItsLambdas(name)) {
            arguments.stream().filter(LambdaExpressionTree.class::isInstance).forEach(lambdasThatRun::add);
        } else if (TestVocabulary.needsAFailure(name)) {
            arguments.stream().filter(LambdaExpressionTree.class::isInstance).forEach(lambdasThatMustFail::add);
        }
        return super.visitMethodInvocation(call, unused);
    }

    /** Notes a call to a method that may have assertions, unless their failures are hidden here. */
    private void addHelperCall(String name, int arguments) {
        if (hidden == 0) {
            helperCalls.add(new HelperCall(name, arguments, mode()));
        }
    }

    /** Reads the assertions that check nothing unless another call is there too. */
    private void readSpecialAssertion(String name, MethodInvocationTree call) {
        List<? extends ExpressionTree> arguments = call.getArguments();
        if (name.equals("assertAll") && arguments.isEmpty()) {
            if (alwaysReached() && hidden == 0 && receiverOf(call) != null) {
                openSoftly.remove(receiverOf(call).toString());
            }
        } else if (name.equals("assertSoftly")) {
            arguments.stream().filter(LambdaExpressionTree.class::isInstance).forEach(lambdasThatCheckSoftly::add);
        } else if (name.equals("verify") && !arguments.isEmpty() && !callsWithAnother.contains(call)
                && arguments.stream().noneMatch(AssertionScanner::isRequestPattern)) {
            note(Risk.VERIFY_WITHOUT_CALL, 1);
        } else if (TestVocabulary.isLibraryAssertion(name, false) && !arguments.isEmpty()) {
            noteSoftAssertion(call);
        }
    }

    /** `verify(getRequestedFor(...))` of WireMock is complete without another call. */
    private static boolean isRequestPattern(ExpressionTree argument) {
        return argument.toString().contains("RequestedFor(");
    }

    /** Notes an assertion on an object, such as `softly.assertThat(total)`. It only counts after `assertAll()`. */
    private void noteSoftAssertion(MethodInvocationTree call) {
        ExpressionTree receiver = receiverOf(call);
        if (receiver != null && !receiver.toString().equals("this") && !isClassName(receiver)) {
            // Nobody can call `assertAll()` on an object without a name.
            boolean named = receiver instanceof IdentifierTree || receiver instanceof MemberSelectTree;
            openSoftly.merge(named ? receiver.toString() : "", 1, Integer::sum);
        }
    }

    /** Says whether an expression is the name of a class, as in `Assertions.assertThat(total)`, and not of a variable. */
    private boolean isClassName(ExpressionTree expression) {
        return (expression instanceof IdentifierTree || expression instanceof MemberSelectTree)
                && Character.isUpperCase(simpleName(expression).charAt(0))
                && !variables.isVariable(simpleName(expression));
    }

    /** Returns what a method is called on, or null. */
    private static ExpressionTree receiverOf(MethodInvocationTree call) {
        return call.getMethodSelect() instanceof MemberSelectTree select ? select.getExpression() : null;
    }

    /** Counts something that a patch must not add. */
    private void note(Risk risk, int times) {
        if (times > 0) {
            risks.merge(risk, times, Integer::sum);
        }
    }

    /** Counts a condition that never changes. `while (true)` is a normal loop. */
    private void noteCondition(ExpressionTree condition) {
        if (condition != null && variables.isConstant(condition)) {
            note(Risk.CONSTANT_CONDITION, 1);
        }
    }

    /** Says whether `abort()` is the one of JUnit and not a method of another object. */
    private static boolean isAssumption(MethodInvocationTree call) {
        return call.getMethodSelect() instanceof IdentifierTree
                || call.getMethodSelect() instanceof MemberSelectTree select
                        && simpleName(select.getExpression()).equals("Assumptions");
    }

    /** Says how sure it is that the code at this place runs. */
    private Mode mode() {
        if (expectedFailures > 0) {
            return Mode.EXPECTED_TO_FAIL;
        }
        return alwaysReached() ? Mode.ALWAYS : Mode.SOMETIMES;
    }

    /** Behind a return, nothing is sure to run: a return that is not in a condition ends the method. */
    private boolean alwaysReached() {
        return conditions == 0 && returns == 0;
    }

    /** Adds one assertion, with what it expects of a condition: that it holds or that it does not. */
    private void count(String name, List<? extends ExpressionTree> subject, List<? extends ExpressionTree> arguments) {
        int holds = 0;
        int doesNotHold = 0;
        if (name.equals("assertTrue") || name.equals("isTrue")) {
            holds = 1;
        } else if (name.equals("assertFalse") || name.equals("isFalse")) {
            doesNotHold = 1;
        } else {
            holds = countText(arguments, TRUE);
            doesNotHold = countText(arguments, FALSE);
        }
        boolean negated = subject.stream().anyMatch(argument -> argument.getKind() == Tree.Kind.LOGICAL_COMPLEMENT);
        Tally one = Tally.one(!TestVocabulary.isWeak(name), alwaysReached());
        add(one.plus(new Tally(0, 0, 0, negated ? doesNotHold : holds, negated ? holds : doesNotHold, 0)));
    }

    /** Adds an assertion, turned around if the test needs it to fail. One whose failure is hidden checks nothing. */
    private void add(Tally assertion) {
        if (hidden > 0) {
            return;
        }
        tally = tally.plus(expectedFailures > 0 ? assertion.expectedToFail() : assertion);
    }

    /** Collects the literals of the arguments, and counts the broad expected exceptions. */
    private void readExpectations(String name, List<? extends ExpressionTree> arguments) {
        LiteralReader reader = new LiteralReader(expectations, variables, name.startsWith("andExpect"));
        // The assertions in the lambdas of `assertAll` are read on their own.
        boolean transparent = TestVocabulary.runsItsLambdas(name);
        arguments.stream()
                .filter(argument -> !(transparent && argument instanceof LambdaExpressionTree))
                .forEach(argument -> reader.scan(argument, null));
        note(Risk.BROAD_EXCEPTION, (int) arguments.stream().filter(AssertionScanner::isBroadException).count());
    }

    /** `Exception.class` and the like: an expected type that nearly every failure matches. */
    static boolean isBroadException(ExpressionTree argument) {
        return argument instanceof MemberSelectTree select
                && select.getIdentifier().contentEquals("class")
                && TestVocabulary.BROAD_EXCEPTIONS.contains(simpleName(select.getExpression()));
    }

    /** Compares constants, or a value with itself. In `assertEquals(0.0, total, 0.0)` the last one is the tolerance. */
    private boolean isTrivial(String name, List<? extends ExpressionTree> arguments) {
        if (!name.startsWith("assert") || arguments.isEmpty()) {
            return false;
        }
        for (int i = 1; i < arguments.size(); i++) {
            if (arguments.get(i).toString().equals(arguments.get(i - 1).toString())) {
                return true;
            }
        }
        return arguments.stream().allMatch(variables::isConstant);
    }

    /** Says whether a link of a chain checks a constant, or a value against itself. */
    private boolean isTrivialLink(MethodInvocationTree chain, List<? extends ExpressionTree> arguments) {
        if (chain.getArguments().isEmpty()) {
            return false;
        }
        ExpressionTree subject = chain.getArguments().getFirst();
        return variables.isConstant(subject)
                || arguments.stream().anyMatch(argument -> argument.toString().equals(subject.toString()));
    }

    /** Counts the arguments that are written exactly like this. */
    private static int countText(List<? extends ExpressionTree> arguments, String text) {
        return (int) arguments.stream().filter(argument -> argument.toString().equals(text)).count();
    }

    /** The `assertThat(...)` at the start of the chain that this call is part of, or null. */
    private static MethodInvocationTree startOfChain(MethodInvocationTree call) {
        MethodInvocationTree current = call;
        while (current != null) {
            if (TestVocabulary.startsChain(nameOf(current), current.getArguments().size())) {
                return current;
            }
            current = current.getMethodSelect() instanceof MemberSelectTree select
                            && select.getExpression() instanceof MethodInvocationTree receiver
                    ? receiver
                    : null;
        }
        return null;
    }

    /** Says whether a call is on this object, with or without `this`. */
    private static boolean isOnThis(MethodInvocationTree call) {
        return call.getMethodSelect() instanceof IdentifierTree
                || call.getMethodSelect() instanceof MemberSelectTree select
                        && select.getExpression() instanceof IdentifierTree receiver
                        && receiver.getName().contentEquals("this");
    }

    /** Returns the name of the method that is called. */
    static String nameOf(MethodInvocationTree call) {
        return simpleName(call.getMethodSelect());
    }

    /** Returns the last part of a name, without its package and its generics. */
    static String simpleName(Tree name) {
        String text = name instanceof MemberSelectTree select ? select.getIdentifier().toString() : name.toString();
        int generics = text.indexOf('<');
        return generics < 0 ? text : text.substring(0, generics);
    }

    /** Counts an assumption that is passed on, as in `values.forEach(Assumptions::assumeTrue)`. */
    @Override
    public Void visitMemberReference(MemberReferenceTree reference, Void unused) {
        if (TestVocabulary.isAssumption(reference.getName().toString(), true)) {
            assumptions++;
        }
        return super.visitMemberReference(reference, unused);
    }

    /** Another object takes the name of one with soft assertions, so nobody can check those any more. */
    @Override
    public Void visitAssignment(AssignmentTree assignment, Void unused) {
        Integer open = openSoftly.remove(assignment.getVariable().toString());
        if (open != null) {
            openSoftly.merge("", open, Integer::sum);
        }
        return super.visitAssignment(assignment, unused);
    }

    /** Counts an `assert` statement. */
    @Override
    public Void visitAssert(AssertTree statement, Void unused) {
        // Weak, because it depends on a JVM option.
        add(Tally.one(false, alwaysReached()));
        return super.visitAssert(statement, unused);
    }

    /** Notes that the method can fail on its own. */
    @Override
    public Void visitThrow(ThrowTree statement, Void unused) {
        canThrow = true;
        return super.visitThrow(statement, unused);
    }

    /** Counts the exceptions that skip a test, and an `AssertionError`, which is an assertion. */
    @Override
    public Void visitNewClass(NewClassTree creation, Void unused) {
        String type = simpleName(creation.getIdentifier());
        if (TestVocabulary.SKIP_EXCEPTIONS.contains(type)) {
            assumptions++;
        } else if (type.equals("AssertionError")) {
            add(Tally.one(true, alwaysReached()));
        }
        return super.visitNewClass(creation, unused);
    }

    /** Counts a `return` after its expression, which still runs. */
    @Override
    public Void visitReturn(ReturnTree statement, Void unused) {
        super.visitReturn(statement, unused);
        if (innerBodies == 0) {
            returns++;
        }
        return null;
    }

    /** Remembers the first value of a local variable for the code after it. */
    @Override
    public Void visitVariable(VariableTree variable, Void unused) {
        super.visitVariable(variable, unused);
        variables.declare(variable);
        return null;
    }

    /** A block has its own variables. */
    @Override
    public Void visitBlock(BlockTree block, Void unused) {
        return inScope(() -> super.visitBlock(block, unused));
    }

    /** If a catch block hides an exception, the code before it may stop anywhere. The resources are part of that code. */
    @Override
    public Void visitTry(TryTree statement, Void unused) {
        Runnable body = () -> {
            scan(statement.getResources(), unused);
            scan(statement.getBlock(), unused);
        };
        hidden += SwallowScanner.hidesFailures(statement) ? 1 : 0;
        if (SwallowScanner.hidesExceptions(statement)) {
            conditionally(body);
        } else {
            inScope(body);
        }
        hidden -= SwallowScanner.hidesFailures(statement) ? 1 : 0;
        scan(statement.getCatches(), unused);
        return scan(statement.getFinallyBlock(), unused);
    }

    /** The condition always runs, and the branches do not. */
    @Override
    public Void visitIf(IfTree branch, Void unused) {
        noteCondition(branch.getCondition());
        scan(branch.getCondition(), unused);
        return conditionally(() -> {
            scan(branch.getThenStatement(), unused);
            scan(branch.getElseStatement(), unused);
        });
    }

    /** Only one side of `a ? b : c` runs. */
    @Override
    public Void visitConditionalExpression(ConditionalExpressionTree choice, Void unused) {
        noteCondition(choice.getCondition());
        return conditionally(() -> super.visitConditionalExpression(choice, unused));
    }

    /** Only one case runs. */
    @Override
    public Void visitSwitch(SwitchTree choice, Void unused) {
        return conditionally(() -> super.visitSwitch(choice, unused));
    }

    /** Only one case runs. */
    @Override
    public Void visitSwitchExpression(SwitchExpressionTree choice, Void unused) {
        return conditionally(() -> super.visitSwitchExpression(choice, unused));
    }

    /** The body may never run. */
    @Override
    public Void visitWhileLoop(WhileLoopTree loop, Void unused) {
        if (!loop.getCondition().toString().equals("(true)")) {
            noteCondition(loop.getCondition());
        }
        return conditionally(() -> super.visitWhileLoop(loop, unused));
    }

    /** The first round always runs, but `break` can end it before an assertion. */
    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree loop, Void unused) {
        return conditionally(() -> super.visitDoWhileLoop(loop, unused));
    }

    /** A label is there for `break`, which works in any block with one. */
    @Override
    public Void visitLabeledStatement(LabeledStatementTree statement, Void unused) {
        return conditionally(() -> super.visitLabeledStatement(statement, unused));
    }

    /** The body may never run. */
    @Override
    public Void visitForLoop(ForLoopTree loop, Void unused) {
        noteCondition(loop.getCondition());
        return conditionally(() -> super.visitForLoop(loop, unused));
    }

    /** The body never runs for an empty list. The literals of the list are the cases of the test. */
    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree loop, Void unused) {
        new LiteralReader(expectations, variables, false).scan(loop.getExpression(), null);
        return conditionally(() -> super.visitEnhancedForLoop(loop, unused));
    }

    /** The handler only runs after an exception. */
    @Override
    public Void visitCatch(CatchTree handler, Void unused) {
        return conditionally(() -> super.visitCatch(handler, unused));
    }

    /** A lambda may never run, except in the calls that are known to run it or to need its failure. */
    @Override
    public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) {
        innerBodies++;
        if (lambdasThatRun.contains(lambda)) {
            inScope(() -> super.visitLambdaExpression(lambda, unused));
            if (lambdasThatCheckSoftly.contains(lambda)) {
                lambda.getParameters().forEach(parameter -> openSoftly.remove(parameter.getName().toString()));
            }
        } else if (lambdasThatMustFail.contains(lambda)) {
            expectedFailures++;
            inScope(() -> super.visitLambdaExpression(lambda, unused));
            expectedFailures--;
        } else {
            conditionally(() -> super.visitLambdaExpression(lambda, unused));
        }
        innerBodies--;
        return null;
    }

    /** Nobody knows when the methods of a local or anonymous class run. */
    @Override
    public Void visitClass(ClassTree type, Void unused) {
        innerBodies++;
        conditionally(() -> super.visitClass(type, unused));
        innerBodies--;
        return null;
    }

    /** Walks through code that may not run. */
    private Void conditionally(Runnable walk) {
        conditions++;
        inScope(walk);
        conditions--;
        return null;
    }

    /** Walks through code whose variables end with it. */
    private Void inScope(Runnable walk) {
        Variables outside = variables;
        variables = variables.copy();
        walk.run();
        variables = outside;
        return null;
    }
}
