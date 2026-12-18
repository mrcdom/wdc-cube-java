package br.com.wdc.store.api.product;

import br.com.wdc.framework.api.ApiError;

/** The failures of the actions on products. */
public enum ProductError implements ApiError {

    /** No such product. */
    NOT_FOUND(404, "No such product.");

    private final int status;
    private final String message;

    ProductError(int status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public int status() {
        return status;
    }

    @Override
    public String message() {
        return message;
    }

}
