package br.com.wdc.store.api.session;

import br.com.wdc.store.api.session.SessionStructs.SignedIn;
import java.util.concurrent.atomic.AtomicReference;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiRun;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpCall;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.api.Public;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Ends a sign-in with the client's SCRAM proof, and starts a session.
 */
public class SignIn {

    /** What runs it: the call over REST, or, on the server, its implementation. */
    public static final AtomicReference<ApiRun<SignIn, Outcome>> RUN = new AtomicReference<>(SignIn::remote);

    /**
     * What it answers.
     *
     * @param signedIn the session started, with its tokens
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SignedIn signedIn, ApiTiming timing) {
    }

    @Schema(description = "The answer to the challenge")
    private Credentials credentials;

    /** The answer to the challenge. */
    public SignIn withCredentials(Credentials credentials) {
        this.credentials = credentials;
        return this;
    }

    public Credentials credentials() {
        return credentials;
    }

    @Operation(summary = "Ends a sign-in")
    @Public
    public Outcome run(ApiSession session) {
        return RUN.get().run(this, session);
    }

    private static Outcome remote(SignIn action, ApiSession session) {
        var reply = HttpCall.current().post("/auth/login")
                .body(action.credentials, Credentials.CODEC)
                .errors(SessionStructs.Error.INVALID_CREDENTIALS, Api.Error.TOO_MANY_REQUESTS)
                .call(session, SignedIn.CODEC);
        return new Outcome(reply.body(), reply.timing());
    }

    /**
     * A user's answer to the challenge: the proof that they know the password, which itself
     * never leaves the client.
     *
     * @param userName who signs in
     * @param proof the client's SCRAM proof, in Base64
     * @param nonce the nonce of the challenge made for {@code userName}
     */
    @Schema(description = "A user's answer to the challenge: the proof that they know the password, which itself never "
            + "leaves the client.")
    public record Credentials(
            @Schema(description = "Who signs in") String userName,
            @Schema(description = "The client's SCRAM proof, in Base64") String proof,
            @Schema(description = "The nonce of the challenge made for `userName`") String nonce) {

        public static final JsonCodec<Credentials> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, Credentials value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("userName");
                Codecs.STRING.write(out, value.userName);
                out.name("proof");
                Codecs.STRING.write(out, value.proof);
                out.name("nonce");
                Codecs.STRING.write(out, value.nonce);
                out.endObject();
            }

            @Override
            public Credentials read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String userName = null;
                String proof = null;
                String nonce = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "userName" -> userName = Codecs.STRING.read(in);
                        case "proof" -> proof = Codecs.STRING.read(in);
                        case "nonce" -> nonce = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new Credentials(userName, proof, nonce);
            }
        };

    }
}
