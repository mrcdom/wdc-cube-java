package br.com.wdc.framework.api.server.sample;

import br.com.wdc.framework.api.ApiError;

public enum ItemError implements ApiError {

    NOT_FOUND(404, "No such item."),
    DUPLICATE(409, "An item with this name already exists.");

    private final int status;
    private final String message;

    ItemError(int status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public String subject() {
        return "item";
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
