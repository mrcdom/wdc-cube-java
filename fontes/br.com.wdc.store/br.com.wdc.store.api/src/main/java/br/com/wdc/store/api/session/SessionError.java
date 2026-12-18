package br.com.wdc.store.api.session;

import br.com.wdc.framework.api.ApiError;

/** The failures of signing in. */
public enum SessionError implements ApiError {

    /**
     * The user name or the password is wrong, the nonce is unknown or expired, or the token is not valid: the same
     * answer for all.
     */
    INVALID_CREDENTIALS(401, "The user name or the password is wrong.");

    private final int status;
    private final String message;

    SessionError(int status, String message) {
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
