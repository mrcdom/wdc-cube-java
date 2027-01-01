package br.com.wdc.framework.cube;

/**
 * A field of a form that shows what is wrong with it: a {@link FieldProp} with its mark, {@link #error}, beside it.
 * The scope declares both at once, the type of the mark inferred from the declaration:
 *
 * <pre>
 * public final MarkedField&lt;String, Message&gt; cpf = markedLiveField(2, FormParam.asString("cpf"), "");
 * </pre>
 *
 * The mark goes to the client as a prop of the scope named after the field, {@code "cpfError"}, typed in the view
 * contract; none is {@code null}. The presenter sets it on the field ({@code scope.cpf.error.set(...)}), or a
 * {@link FormChecks} sets it from the field's checks. A view draws it next to the field: {@code scope.cpfError}.
 *
 * @param <T> the type of the value
 * @param <M> the type of the mark: the application's message
 */
public final class MarkedField<T, M> extends FieldProp<T> {

    /** What is wrong with the field, {@code null} for nothing; a remote client gets it as {@code "<field>Error"}. */
    public final Prop<M> error;

    MarkedField(Scope owner, int code, FormParam<T> param, T initial, boolean live) {
        super(owner, code, param, initial, live);
        this.error = new Prop<>(owner, param.name() + "Error", null, false);
    }
}
