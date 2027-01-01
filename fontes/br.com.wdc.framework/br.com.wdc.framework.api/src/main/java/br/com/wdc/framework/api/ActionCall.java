package br.com.wdc.framework.api;

/**
 * One call of an action as it goes over the wire, before the credentials.
 *
 * @param method       the HTTP method
 * @param uri          the path and the query string, relative to the API's base ({@code /products/7?x=1})
 * @param body         the body, JSON in UTF-8; {@code null} for none
 * @param isPublic     whether the action runs without a session: the call goes without credentials
 * @param acceptsBytes whether the answer is bytes ({@code Accept: application/octet-stream}), not JSON
 * @param prefersTask  whether the call asks to be answered with a task to follow
 *                     ({@value Api#PREFER_HEADER}: {@value Api#RESPOND_ASYNC})
 */
public record ActionCall(HttpMethod method, String uri, byte[] body, boolean isPublic, boolean acceptsBytes,
        boolean prefersTask) {

    /** A call answered when the action is done. */
    public ActionCall(HttpMethod method, String uri, byte[] body, boolean isPublic, boolean acceptsBytes) {
        this(method, uri, body, isPublic, acceptsBytes, false);
    }
}
