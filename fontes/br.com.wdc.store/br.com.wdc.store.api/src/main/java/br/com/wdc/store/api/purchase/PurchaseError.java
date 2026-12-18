package br.com.wdc.store.api.purchase;

import br.com.wdc.framework.api.ApiError;

/** The failures of the actions on purchases. */
public enum PurchaseError implements ApiError {

    /** A line has no product, or a quantity under 1. */
    INVALID_ITEM(400, "A line of the purchase has no product, or a quantity under 1."),

    /** A product of the purchase does not exist. */
    PRODUCT_NOT_FOUND(404, "A product of the purchase does not exist."),

    /** No such purchase of the signed-in user. */
    NOT_FOUND(404, "No such purchase of the signed-in user.");

    private final int status;
    private final String message;

    PurchaseError(int status, String message) {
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
