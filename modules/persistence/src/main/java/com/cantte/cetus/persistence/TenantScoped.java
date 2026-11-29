package com.cantte.cetus.persistence;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An entity that belongs to one account: the API loads it with the account ({@code findForAccount}), or through
 * {@link #via its parent} once that one is checked, never by its ID alone. The {@code TenantUnscopedLookup} check
 * enforces it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TenantScoped {

    /** The parent that holds the account, for an entity without one of its own; empty when it has it. */
    String via() default "";
}
