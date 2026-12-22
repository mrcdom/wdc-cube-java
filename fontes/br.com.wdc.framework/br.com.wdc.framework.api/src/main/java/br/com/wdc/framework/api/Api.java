package br.com.wdc.framework.api;

/** What holds for every action of an API. */
public final class Api {

    /** The failures every action may answer with, without declaring them. Their subject is {@code api}. */
    public enum Error implements ApiError {

        /** No session, or a session that ended: sign in again. */
        SESSION_EXPIRED(401, "The session is over. Sign in again to go on."),

        /** The user may not do this. */
        FORBIDDEN(403, "You may not do this."),

        /** A value of the request is missing, or is not what its field takes. */
        INVALID_INPUT(400, "The request has an invalid value."),

        /** No action answers on this route. */
        NOT_FOUND(404, "No action answers on this route."),

        /** An action answers on this route, but not to this method. */
        METHOD_NOT_ALLOWED(405, "The action on this route does not answer to this method."),

        /** Too many requests: wait the seconds in the {@code seconds} parameter. */
        TOO_MANY_REQUESTS(429, "Too many requests. Wait and try again."),

        /** What the action needs is out of reach for now (the database does not answer): try again in a moment. */
        UNAVAILABLE(503, "The service is unavailable now. Try again in a moment."),

        /** Anything that is not an expected failure. The detail stays in the server's log. */
        INTERNAL(500, "Something went wrong on the server.");

        private final int status;
        private final String message;

        Error(int status, String message) {
            this.status = status;
            this.message = message;
        }

        @Override
        public String subject() {
            return "api";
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

    /** The header that names a call, so a write sent again is carried out once. */
    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    /**
     * The header that names the client: a random id each application makes once and sends on every request. A write's
     * answer kept to be given again ({@value #REQUEST_ID_HEADER}) is the user's, or, for a public write, this client's.
     */
    public static final String CLIENT_ID_HEADER = "X-Client-Id";

    private Api() {
        // prevent instantiation
    }

}
