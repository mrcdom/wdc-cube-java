package br.com.wdc.framework.api;

/** What holds for every action of an API. */
public final class Api {

    /**
     * The failures every application shares; their subject is {@code api}. A client takes any of them from any action:
     * the server answers them around the action too (no such route, a copy still being carried out). An implementation
     * answers one {@link #isDeclaredByTheAction() declared by the action} only when its action declares it; otherwise
     * the server answers {@link #INTERNAL}.
     */
    public enum Error implements ApiError {

        /** No session, or a session that ended: sign in again. */
        SESSION_EXPIRED(401, "The session is over. Sign in again to go on.", false),

        /** The user may not do this. */
        FORBIDDEN(403, "You may not do this.", true),

        /**
         * A value of the request is missing, or is not what its field takes. The only one whose message may be the
         * detail of the refusal: it tells the caller what to change in the request.
         */
        INVALID_INPUT(400, "The request has an invalid value.", false),

        /** No action answers on this route, or what the action looks for does not exist. */
        NOT_FOUND(404, "What the request asks for was not found.", true),

        /** An action answers on this route, but not to this method. */
        METHOD_NOT_ALLOWED(405, "The action on this route does not answer to this method.", false),

        /**
         * A copy of this write (the same {@value Api#REQUEST_ID_HEADER}) is still being carried out: sent again later,
         * it gets the first one's answer.
         */
        IN_PROGRESS(409, "A copy of this request is still being carried out. Send it again later.", false),

        /** Too many requests: wait the seconds in the {@code seconds} parameter, when it is there. */
        TOO_MANY_REQUESTS(429, "Too many requests. Wait and try again.", true),

        /** What the action needs is out of reach for now (the database does not answer): try again in a moment. */
        UNAVAILABLE(503, "The service is unavailable now. Try again in a moment.", false),

        /** Anything that is not an expected failure. The detail stays in the server's log. */
        INTERNAL(500, "Something went wrong on the server.", false);

        private final int status;
        private final String message;
        private final boolean declaredByTheAction;

        Error(int status, String message, boolean declaredByTheAction) {
            this.status = status;
            this.message = message;
            this.declaredByTheAction = declaredByTheAction;
        }

        /**
         * Whether an implementation answers it only when its action declares it: {@link #FORBIDDEN},
         * {@link #NOT_FOUND} and {@link #TOO_MANY_REQUESTS}, which say something of the action itself, so its contract
         * and the API's description list them. The others any action may answer.
         */
        public boolean isDeclaredByTheAction() {
            return declaredByTheAction;
        }

        /**
         * What a failure told only by its HTTP status means, one the API did not write (a proxy's, the web server's):
         * the error with that status; {@link #UNAVAILABLE} for a gateway's 502 or 504; {@link #INTERNAL} for any other.
         */
        public static Error ofStatus(int status) {
            for (var error : values()) {
                if (error.status == status) {
                    return error;
                }
            }
            return status == 502 || status == 504 ? UNAVAILABLE : INTERNAL;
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
     * answer kept to be given again ({@value #REQUEST_ID_HEADER}) is the user's and this client's, or, for a call
     * without a user, this client's alone.
     */
    public static final String CLIENT_ID_HEADER = "X-Client-Id";

    /**
     * The header of the client's time zone, an IANA id ({@code America/Sao_Paulo}) or an offset ({@code -03:00}), sent
     * with {@code Accept-Language}: what the action shows, its "today", is in the client's.
     */
    public static final String TIME_ZONE_HEADER = "X-Time-Zone";

    /**
     * The header a client sends, {@value #RESPOND_ASYNC}, to ask that an action that reports how far it got
     * ({@link ApiAction.Reporting}) answer at once with a task to follow, instead of when it is done (RFC 7240).
     */
    public static final String PREFER_HEADER = "Prefer";

    /** The preference of {@value #PREFER_HEADER} that asks for a task. */
    public static final String RESPOND_ASYNC = "respond-async";

    /**
     * Where the tasks are followed, under the API's base: {@code GET /tasks/{task}} answers {@code 202} with the last
     * report while it runs, then the action's own answer; {@code DELETE /tasks/{task}} says it is no longer wanted.
     * No action's route starts with it.
     */
    public static final String TASKS_ROUTE = "/tasks";

    /** The longest {@value #CLIENT_ID_HEADER} and {@value #REQUEST_ID_HEADER} a server accepts (a UUID has 36 characters). */
    public static final int CLIENT_ID_MAX_LENGTH = 64;

    private Api() {
        // prevent instantiation
    }

}
