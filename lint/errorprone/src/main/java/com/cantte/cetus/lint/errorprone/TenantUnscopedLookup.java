package com.cantte.cetus.lint.errorprone;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.BugPattern;
import com.google.errorprone.ErrorProneFlags;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.tools.javac.code.Attribute;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Type;
import java.util.Set;
import javax.inject.Inject;

/**
 * Loading an entity of one account by its ID alone, or all of them, from code that serves one account: whoever
 * passes another account's ID gets its data. The packages that cross accounts by design (the platform admin) are
 * listed in {@code -XepOpt:TenantUnscopedLookup:CrossTenantPackages}.
 */
@BugPattern(
        summary = "Loads a @TenantScoped entity without its account",
        severity = BugPattern.SeverityLevel.ERROR,
        linkType = BugPattern.LinkType.NONE)
public final class TenantUnscopedLookup extends BugChecker implements BugChecker.MethodInvocationTreeMatcher {

    private static final String TENANT_SCOPED = "com.cantte.cetus.persistence.TenantScoped";
    private static final String PANACHE = "io.quarkus.hibernate.orm.panache.";
    private static final String ENTITY_MANAGER = "jakarta.persistence.EntityManager";
    private static final Set<String> BY_ID = Set.of("findById", "findByIdOptional", "deleteById");
    private static final Set<String> EVERY = Set.of("listAll", "streamAll", "findAll", "deleteAll");

    private final ImmutableList<String> packagesCrossTenant;

    /** For the service loader, which needs it; Error Prone builds the check with the other one. */
    public TenantUnscopedLookup() {
        this(ErrorProneFlags.empty());
    }

    @Inject
    public TenantUnscopedLookup(ErrorProneFlags flags) {
        packagesCrossTenant = flags.getListOrEmpty("TenantUnscopedLookup:CrossTenantPackages");
    }

    @Override
    public Description matchMethodInvocation(MethodInvocationTree tree, VisitorState state) {
        MethodSymbol method = ASTHelpers.getSymbol(tree);
        String name = method.getSimpleName().toString();
        String owner = method.owner.getQualifiedName().toString();
        Symbol entity;
        if (owner.startsWith(PANACHE)
                && (BY_ID.contains(name)
                        || EVERY.contains(name)
                        || (name.equals("count") && tree.getArguments().isEmpty()))) {
            entity = receiver(tree, state);
        } else if (owner.equals(ENTITY_MANAGER) && name.equals("find")) {
            entity = classLiteral(tree.getArguments().getFirst());
        } else {
            return Description.NO_MATCH;
        }
        if (entity == null || !ASTHelpers.hasAnnotation(entity, TENANT_SCOPED, state) || crossesTenants(state)) {
            return Description.NO_MATCH;
        }
        return buildDescription(tree).setMessage(message(entity)).build();
    }

    /** The entity class the static Panache method is called on, or the enclosing one when unqualified. */
    private static Symbol receiver(MethodInvocationTree tree, VisitorState state) {
        ExpressionTree receiver = ASTHelpers.getReceiver(tree);
        if (receiver == null) {
            ClassTree enclosing = state.findEnclosing(ClassTree.class);
            return enclosing == null ? null : ASTHelpers.getSymbol(enclosing);
        }
        Symbol symbol = ASTHelpers.getSymbol(receiver);
        if (symbol instanceof Symbol.ClassSymbol) {
            return symbol;
        }
        Type type = ASTHelpers.getType(receiver);
        return type == null ? null : type.tsym;
    }

    /** {@code X} of an argument {@code X.class}. */
    private static Symbol classLiteral(ExpressionTree argument) {
        Type type = ASTHelpers.getType(argument);
        if (type == null || type.getTypeArguments().isEmpty()) {
            return null;
        }
        return type.getTypeArguments().getFirst().tsym;
    }

    private boolean crossesTenants(VisitorState state) {
        ExpressionTree name = state.getPath().getCompilationUnit().getPackageName();
        String unit = name == null ? "" : state.getSourceForNode(name);
        return packagesCrossTenant.stream().anyMatch(each -> unit.equals(each) || unit.startsWith(each + "."));
    }

    private static String message(Symbol entity) {
        String via = via(entity);
        String instead = via.isEmpty()
                ? "use its findForAccount(accountId, id), or a query that names the account"
                : "load it through its " + via + ", checked against the account, e.g. a method that takes the " + via
                        + "'s ID";
        return entity.getSimpleName() + " belongs to one account and is loaded without it: " + instead + ".";
    }

    private static String via(Symbol entity) {
        for (var annotation : entity.getAnnotationMirrors()) {
            if (annotation.getAnnotationType().toString().equals(TENANT_SCOPED)) {
                for (var value : annotation.getElementValues().entrySet()) {
                    if (value.getKey().getSimpleName().contentEquals("via")
                            && value.getValue() instanceof Attribute.Constant constant) {
                        return (String) constant.getValue();
                    }
                }
            }
        }
        return "";
    }
}
