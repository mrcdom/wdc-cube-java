package br.com.wdc.framework.cube;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An action of a scope that a remote client fires: its event code and the names of the values it reads from the form
 * data, in order. It goes on the action field, next to the scope's {@code CLASS_ID}:
 *
 * <pre>
 * &#64;Event(1)
 * public Action onRemove = Action.NOOP;
 *
 * &#64;Event(value = 2, params = "p.quantity")
 * public ActionOf&lt;Integer&gt; onModifyQuantity = ActionOf.noop();
 * </pre>
 *
 * The scope declares the contract and the presenter binds to it: binding a code the scope does not declare, or with
 * other values, fails when the presenter is made ({@link AbstractPresenter#action(int, br.com.wdc.framework.commons.function.ThrowingRunnable)}).
 * The client's side of the contract is generated from these declarations.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Event {

    /** The event code, unique in the scope. */
    int value();

    /** The form data names the action reads, in the order it takes them. */
    String[] params() default {};
}
