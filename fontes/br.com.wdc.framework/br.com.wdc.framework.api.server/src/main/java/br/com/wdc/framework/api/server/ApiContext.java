package br.com.wdc.framework.api.server;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.ProgressSink;
import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.domain.security.SecurityContext;

/**
 * The context of one call of an action, that the {@link ApiInvoker} builds for its implementation.
 *
 * @param user          the signed-in user, resolved by the server from the session's access token and never read from
 *                      the request; {@code null} for a public action called without a session
 * @param clientAddress the address of whoever called: over REST, the client's (behind a trusted proxy, the one it
 *                      tells); in the same process, the one the application gives its runner, {@code null}
 *                      for none
 * @param locale        the language and time zone of the call, both always there: the client's, as {@link ApiLocales}
 *                      resolves them, or the server's defaults. They are the client's input, for what the action
 *                      shows — texts in the language, the day "today" is — and never for what it may do
 * @param clock         the clock of "now" in the call's time zone
 * @param answerHeaders the headers the implementation puts in the answer ({@link #header})
 * @param progress      where the implementation's reports go ({@link #progress(ApiAction.Reporting)}): the caller's,
 *                      or {@link ProgressSink#none()} when nobody listens
 */
public record ApiContext(SecurityContext user, String clientAddress, ClientLocale locale, Clock clock,
        Map<String, String> answerHeaders, ProgressSink<Object> progress) {

    /** A context whose reports go nowhere. */
    public ApiContext(SecurityContext user, String clientAddress, ClientLocale locale, Clock clock,
            Map<String, String> answerHeaders) {
        this(user, clientAddress, locale, clock, answerHeaders, ProgressSink.none());
    }

    /** A context whose answer has no headers yet, in the server's default language and time zone. */
    public ApiContext(SecurityContext user, String clientAddress) {
        this(user, clientAddress, ApiLocales.DEFAULT, ClientLocale.UNKNOWN);
    }

    /** A context whose answer has no headers yet, in what {@code locales} makes of what the client told. */
    public ApiContext(SecurityContext user, String clientAddress, ApiLocales locales, ClientLocale told) {
        this(user, clientAddress, locales.resolve(told), locales.clockOf(locales.resolve(told)),
                new LinkedHashMap<>());
    }

    /** The call's language: one tag. */
    public String language() {
        return locale.language();
    }

    /** The call's time zone. */
    public ZoneId zone() {
        return clock.getZone();
    }

    /** The day it is in the call's time zone. */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * Puts a header in the answer: something the action's {@code Outcome} reads apart from the body
     * ({@code reply.header(name)}). Over REST it goes as a header; in the same process it reaches the {@code Outcome}
     * as it is.
     */
    public void header(String name, String value) {
        answerHeaders.put(name, value);
    }

    /**
     * Where an action that reports how far it got reports, typed by the action: what it reports reaches the caller
     * that runs it with a sink — a presenter's delivery, in the same process, or a task over REST — and nothing when
     * the caller listens to nothing. {@link ProgressSink#wanted()} is {@code false} once the caller no longer wants
     * the answer: a long implementation checks it and may stop, by throwing, which undoes a write's transaction.
     */
    @SuppressWarnings("unchecked")
    public <P> ProgressSink<P> progress(ApiAction.Reporting<?, P> action) {
        return (ProgressSink<P>) progress;
    }

    /** The signed-in user; {@link Api.Error#SESSION_EXPIRED} when there is none. */
    public SecurityContext requireUser() {
        if (user == null) {
            throw new ApiException(Api.Error.SESSION_EXPIRED);
        }
        return user;
    }

    /**
     * The signed-in user, who must hold one of these roles: {@link Api.Error#SESSION_EXPIRED} when there is no user,
     * {@link Api.Error#FORBIDDEN} when the user holds none of them.
     */
    public SecurityContext requireRole(Collection<String> roles) {
        var signedIn = requireUser();
        var held = signedIn.roles();
        if (held == null || roles.stream().noneMatch(held::contains)) {
            throw new ApiException(Api.Error.FORBIDDEN);
        }
        return signedIn;
    }

}
