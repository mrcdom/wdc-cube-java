package br.com.wdc.framework.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * The {@link ActionTransport} of an application: each call goes through an {@link ApiTransport} with the session's
 * credentials.
 * <ul>
 * <li>A call that is not public carries the session's access token in {@code Authorization: Bearer}; one refused as
 * expired ({@code 401 api.SESSION_EXPIRED}) is renewed once through the session, and the call made
 * again.</li>
 * <li>Every call carries the client's id ({@value Api#CLIENT_ID_HEADER}), made once per application, and its language
 * ({@code Accept-Language}) and time zone ({@value Api#TIME_ZONE_HEADER}), when it tells them.</li>
 * <li>A write carries a new {@value Api#REQUEST_ID_HEADER} — the same when it is sent again after a renewal — so the
 * server carries it out once however many times it arrives.</li>
 * </ul>
 */
public final class SessionTransport implements ActionTransport {

    private final ApiTransport http;
    private final ApiSession session;
    private final String clientId;
    private final Supplier<ClientLocale> locale;

    /**
     * @param http     what sends each request
     * @param session  the session whose token goes with each call
     * @param clientId the client's id, the same for every call of the application
     */
    public SessionTransport(ApiTransport http, ApiSession session, String clientId) {
        this(http, session, clientId, () -> ClientLocale.UNKNOWN);
    }

    /**
     * @param http     what sends each request
     * @param session  the session whose token goes with each call
     * @param clientId the client's id, the same for every call of the application
     * @param locale   the language and time zone each call goes with, asked at each call
     */
    public SessionTransport(ApiTransport http, ApiSession session, String clientId, Supplier<ClientLocale> locale) {
        this.http = Objects.requireNonNull(http, "http");
        this.session = Objects.requireNonNull(session, "session");
        this.clientId = Objects.requireNonNull(clientId, "clientId");
        this.locale = Objects.requireNonNull(locale, "locale");
    }

    /** The client's id it sends. */
    public String clientId() {
        return clientId;
    }

    @Override
    public ApiTransport.Response send(ActionCall call) {
        var headers = new LinkedHashMap<String, String>();
        headers.put("Accept", call.acceptsBytes() ? "application/octet-stream" : "application/json");
        if (call.body() != null) {
            headers.put("Content-Type", "application/json");
        }
        headers.put(Api.CLIENT_ID_HEADER, clientId);
        var told = locale.get();
        if (told != null && told.language() != null) {
            headers.put("Accept-Language", told.language());
        }
        if (told != null && told.timeZone() != null) {
            headers.put(Api.TIME_ZONE_HEADER, told.timeZone());
        }
        if (call.method().isWrite()) {
            headers.put(Api.REQUEST_ID_HEADER, http.newId());
        }
        if (call.prefersTask()) {
            headers.put(Api.PREFER_HEADER, Api.RESPOND_ASYNC);
        }
        var token = call.isPublic() ? null : session.accessToken();
        var response = send(call, headers, token);
        if (response.status() == 401 && token != null && sessionExpired(response) && session.renew(token)) {
            response = send(call, headers, session.accessToken());
        }
        return response;
    }

    private ApiTransport.Response send(ActionCall call, Map<String, String> headers, String token) {
        var sent = new LinkedHashMap<>(headers);
        if (token != null) {
            sent.put("Authorization", "Bearer " + token);
        }
        return http.send(call.method().name(), call.uri(), sent, call.body());
    }

    private static boolean sessionExpired(ApiTransport.Response response) {
        var failure = HttpActionRunner.failureBodyOf(response);
        return failure != null && Api.Error.SESSION_EXPIRED.code().equals(failure.code());
    }

}
