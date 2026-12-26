package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How the variables of one file change after their declaration: other values, and calls such as `expected.clear()`.
 * They are found by name. A local variable only has the changes of its own method.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ValueChanges {

    /** Methods that keep what an object has and add to it. */
    private static final Pattern ADDS = Pattern.compile("(?:add|append|push|offer|insert)\\w*");
    /** Methods that can take away or replace what an object has. */
    private static final Pattern REPLACES = Pattern.compile(
            "(?:set|clear|put|remove|replace|retain|compute|merge|poll|pop|delete|fill|sort|reverse|shuffle|swap|reset|arraycopy)\\w*");
    /** Classes whose methods change their arguments. */
    private static final Set<String> TOOLS = Set.of("Arrays", "Collections", "System");

    /** What a change does to the value that a variable had. */
    private enum Kind { ASSIGNED, ADDED, REPLACED, COUNTED }

    /** One change, with the expressions that the new value comes from. */
    private record Change(Kind kind, List<? extends ExpressionTree> values) {}

    private final Map<String, List<Change>> everywhere = new HashMap<>();
    private final Map<Tree, Map<String, List<Change>>> byMethod = new IdentityHashMap<>();
    /** What each field of the file starts with, as `Class.field`. */
    private final Map<String, ExpressionTree> fields = new HashMap<>();
    private final Set<String> fieldNames = new HashSet<>();
    private final Set<String> variableNames = new HashSet<>();

    /** Reads a whole file. */
    ValueChanges(Tree file) {
        new ChangeScanner().scan(file, null);
    }

    /**
     * Returns the changes that a method sees, by name.
     *
     * @param method the method, or null for the code outside methods
     */
    View seenBy(MethodTree method) {
        return new View(method == null ? Map.of() : byMethod.getOrDefault(method, Map.of()));
    }

    /** Says whether a field, a parameter or a local variable of the file has this name. */
    boolean isVariable(String name) {
        return variableNames.contains(name);
    }

    /** Returns what a field of a class in this file starts with, or null. */
    ExpressionTree fieldOf(String type, String field) {
        return fields.get(type + "." + field);
    }

    /** Returns the name of a variable, or null. For an element, as in `sizes[0]`, it is that of the array. */
    private static String nameOf(ExpressionTree target) {
        ExpressionTree variable = target;
        while (variable instanceof ArrayAccessTree element) {
            variable = element.getExpression();
        }
        return variable instanceof IdentifierTree || variable instanceof MemberSelectTree
                ? AssertionScanner.simpleName(variable)
                : null;
    }

    /** The changes from the place of one method. */
    final class View {

        private final Map<String, List<Change>> local;
        /** The texts of {@link #describe}, which are asked for at every use of a name. */
        private final Map<String, String> descriptions = new HashMap<>();

        /** @param local the changes in the method, for each variable that is declared in it */
        private View(Map<String, List<Change>> local) {
            this.local = local;
        }

        /** A name that is a field too may mean the field, so it has the changes of the whole file. */
        private List<Change> of(String name) {
            boolean isLocal = local.containsKey(name) && !fieldNames.contains(name);
            return isLocal ? local.get(name) : everywhere.getOrDefault(name, List.of());
        }

        /** Returns the expressions that later values of a name come from. */
        List<ExpressionTree> valuesOf(String name) {
            return of(name).stream().<ExpressionTree>flatMap(change -> change.values().stream()).toList();
        }

        /**
         * Says how a name changes, or returns an empty text if it keeps what it starts with. One more change gives another
         * text, and with it other expected values.
         */
        String describe(String name) {
            return descriptions.computeIfAbsent(name, this::newDescription);
        }

        /** Counts the changes of a name and writes them down. */
        private String newDescription(String name) {
            long assigned = count(name, Kind.ASSIGNED);
            long replaced = count(name, Kind.REPLACED);
            return (assigned == 0 ? "" : " (one of %d values)".formatted(assigned + 1))
                    + (replaced == 0 ? "" : " (changed %d times)".formatted(replaced))
                    + (count(name, Kind.COUNTED) == 0 ? "" : " (counted)");
        }

        /** Counts the changes of one kind. */
        private long count(String name, Kind kind) {
            return of(name).stream().filter(change -> change.kind() == kind).count();
        }
    }

    /** Finds the changes. Methods of local and anonymous classes belong to the method around them. */
    private final class ChangeScanner extends TreeScanner<Void, Void> {

        /** The changes in the method that the scanner is in, or null outside methods. */
        private Map<String, List<Change>> inMethod;
        private final Set<String> locals = new HashSet<>();

        /** Notes what the fields start with. */
        @Override
        public Void visitClass(ClassTree type, Void unused) {
            for (Tree member : type.getMembers()) {
                if (member instanceof VariableTree field) {
                    fieldNames.add(field.getName().toString());
                    fields.put(type.getSimpleName() + "." + field.getName(), field.getInitializer());
                }
            }
            return super.visitClass(type, unused);
        }

        /** Collects the changes in a method, and keeps those of the variables that it declares. */
        @Override
        public Void visitMethod(MethodTree method, Void unused) {
            if (inMethod != null) {
                return super.visitMethod(method, unused);
            }
            inMethod = new HashMap<>();
            locals.clear();
            super.visitMethod(method, unused);
            Map<String, List<Change>> ofLocals = new HashMap<>();
            locals.forEach(name -> ofLocals.put(name, inMethod.getOrDefault(name, List.of())));
            byMethod.put(method, ofLocals);
            inMethod = null;
            return null;
        }

        /** Notes the name of a variable. */
        @Override
        public Void visitVariable(VariableTree variable, Void unused) {
            String name = variable.getName().toString();
            variableNames.add(name);
            locals.add(name);
            return super.visitVariable(variable, unused);
        }

        /** Notes a name that gets a new value. */
        @Override
        public Void visitAssignment(AssignmentTree assignment, Void unused) {
            note(assignment.getVariable(), Kind.ASSIGNED, List.of(assignment.getExpression()));
            return super.visitAssignment(assignment, unused);
        }

        /** Notes a name that changes, as in `total += 1`. */
        @Override
        public Void visitCompoundAssignment(CompoundAssignmentTree assignment, Void unused) {
            note(assignment.getVariable(), Kind.ASSIGNED, List.of(assignment.getExpression()));
            return super.visitCompoundAssignment(assignment, unused);
        }

        /** Notes a name that is counted up or down. */
        @Override
        public Void visitUnary(UnaryTree operation, Void unused) {
            switch (operation.getKind()) {
                case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
                        note(operation.getExpression(), Kind.COUNTED, List.of());
                default -> { }
            }
            return super.visitUnary(operation, unused);
        }

        /** Notes a call that changes the object that it is on, or an array or list that it gets. */
        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            Kind kind = kindOf(AssertionScanner.nameOf(call));
            if (kind != null && call.getMethodSelect() instanceof MemberSelectTree select) {
                if (TOOLS.contains(AssertionScanner.simpleName(select.getExpression()))) {
                    call.getArguments().forEach(argument -> note(argument, kind, call.getArguments()));
                } else {
                    note(select.getExpression(), kind, call.getArguments());
                }
            }
            return super.visitMethodInvocation(call, unused);
        }

        /** Notes such a call that is passed on, as in `sizes.forEach(expected::remove)`. */
        @Override
        public Void visitMemberReference(MemberReferenceTree reference, Void unused) {
            Kind kind = kindOf(reference.getName().toString());
            if (kind != null) {
                note(reference.getQualifierExpression(), kind, List.of());
            }
            return super.visitMemberReference(reference, unused);
        }

        /** Returns what a method does to its object, by its name, or null if it does not change it. */
        private static Kind kindOf(String method) {
            if (ADDS.matcher(method).matches()) {
                return Kind.ADDED;
            }
            return REPLACES.matcher(method).matches() ? Kind.REPLACED : null;
        }

        /** Adds a change to those of the name. */
        private void note(ExpressionTree target, Kind kind, List<? extends ExpressionTree> values) {
            String name = nameOf(target);
            if (name == null) {
                return;
            }
            Change change = new Change(kind, values);
            everywhere.computeIfAbsent(name, key -> new ArrayList<>()).add(change);
            if (inMethod != null) {
                inMethod.computeIfAbsent(name, key -> new ArrayList<>()).add(change);
            }
        }
    }
}
