package br.com.wdc.framework.api.server;

import br.com.wdc.framework.domain.security.SecurityContext;

/** What tells the user of an access token. */
@FunctionalInterface
public interface ApiAuthenticator {

    /** The user of the access token; {@code null} when it is unknown, expired, or its session ended. */
    SecurityContext resolve(String accessToken);

}
