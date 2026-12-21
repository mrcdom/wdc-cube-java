package br.com.wdc.store.api.session;

import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.Public;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.api.JsonCodec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Ends the session of the refresh token, and the persistent sign-in of the persistent token: a copy of it kept elsewhere
 * signs no one in afterwards.
 */
public class SignOut {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SignOut, Outcome>> RUN = new AtomicReference<>(SignOut::remote);

    /**
     * What it answers: no body.
     *
     * @param timing how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(ApiTiming timing) {
    }

    private Tokens tokens = new Tokens(null, null);

    /** The refresh token of the session to end. */
    public SignOut withRefreshToken(String refreshToken) {
        this.tokens = new Tokens(refreshToken, this.persistentToken());
        return this;
    }

    public String refreshToken() {
        return tokens != null ? tokens.refreshToken() : null;
    }

    /** The persistent token of the sign-in to end, when the client kept one. */
    public SignOut withPersistentToken(String persistentToken) {
        this.tokens = new Tokens(this.refreshToken(), persistentToken);
        return this;
    }

    public String persistentToken() {
        return tokens != null ? tokens.persistentToken() : null;
    }

    @Operation(summary = "Ends a session")
    @Public
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(SignOut action, ApiSession session) {
        var reply = HttpCall.current().post("/auth/logout")
                .body(action.tokens, Tokens.CODEC)
                .call(session, Codecs.VOID);
        return new Outcome(reply.timing());
    }

    /**
     * What a sign-out ends.
     *
     * @param refreshToken    the refresh token of the session
     * @param persistentToken the persistent token of the sign-in, when the client kept one
     */
    @Schema(description = "What a sign-out ends: the session of the refresh token, and the persistent sign-in of the persistent token.")
    public record Tokens(
            @Schema(description = "The refresh token of the session") String refreshToken,
            @Schema(description = "The persistent token of the sign-in, when the client kept one") String persistentToken) {

        public static final JsonCodec<Tokens> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, Tokens value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("refreshToken");
                Codecs.STRING.write(out, value.refreshToken);
                out.name("persistentToken");
                Codecs.STRING.write(out, value.persistentToken);
                out.endObject();
            }

            @Override
            public Tokens read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String refreshToken = null;
                String persistentToken = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "refreshToken" -> refreshToken = Codecs.STRING.read(in);
                        case "persistentToken" -> persistentToken = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new Tokens(refreshToken, persistentToken);
            }
        };
    }

}
