package br.com.wdc.framework.cube.remote.bridge.java.model;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Parsed representation of a single server message received over WebSocket.
 * <p>
 * Its {@code requestId} is the last client request the host ran: the message answers that request and every one
 * before it, or is a push of the host's (a load's answer) after it. Every message updates the {@link ScopeMap};
 * {@link #scopes()} holds each scope the message carried as it is after it — a scope sent as a patch, merged into what
 * the client had. {@link #storageDelta()} is what the host changed in the client's storage, as it came (ciphered): the
 * client has already kept it.
 */
public record HostResponse(Long requestId, String uri,
                           List<ScopeSnapshot> scopes,
                           List<String> releasedViews,
                           Map<String, Object> storageDelta) {

    public HostResponse {
        scopes = scopes != null ? Collections.unmodifiableList(scopes) : Collections.emptyList();
        releasedViews = releasedViews != null ? Collections.unmodifiableList(releasedViews) : Collections.emptyList();
    }

    /** Whether this response contains at least one scope update. */
    public boolean hasScopes() {
        return !scopes.isEmpty();
    }

}
