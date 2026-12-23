package br.com.wdc.store.api.purchase;

import br.com.wdc.framework.api.ApiError;

/** What more than one action on purchases uses: the structures they share, and the failures they answer. */
public final class PurchaseStructs {

    private PurchaseStructs() {
    }

    /** The failures of the actions on purchases. */
    public enum Error implements ApiError {

        /** No line, more than 1000, or a line with no product or a quantity under 1. */
        INVALID_ITEM(400, "A purchase has 1 to 1000 lines, each with a product and a quantity of at least 1."),

        /** A product of the purchase does not exist. */
        PRODUCT_NOT_FOUND(404, "A product of the purchase does not exist."),

        /** No such purchase of the signed-in user. */
        NOT_FOUND(404, "No such purchase of the signed-in user.");

        private final int status;
        private final String message;

        Error(int status, String message) {
            this.status = status;
            this.message = message;
        }

        @Override
        public String subject() {
            return "purchase";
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
}
