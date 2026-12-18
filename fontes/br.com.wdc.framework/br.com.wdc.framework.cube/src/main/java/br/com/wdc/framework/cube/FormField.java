package br.com.wdc.framework.cube;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A prop of the scope that a remote client writes back in the form data, under the field's name, for the scope's
 * {@link Scope#onSync sync} to read (what the user types, before an action runs). Part of the contract generated for
 * the client, like {@link Event}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface FormField {
}
