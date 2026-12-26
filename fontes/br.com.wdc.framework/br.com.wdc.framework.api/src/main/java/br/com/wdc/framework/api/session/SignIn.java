package br.com.wdc.framework.api.session;

import br.com.wdc.framework.api.ActionAnswer;
import br.com.wdc.framework.api.ActionBody;
import br.com.wdc.framework.api.ActionContract;
import br.com.wdc.framework.api.ActionRequest;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiAction;
import br.com.wdc.framework.api.ApiReply;
import br.com.wdc.framework.api.ApiTiming;
import br.com.wdc.framework.api.Codecs;
import br.com.wdc.framework.api.HttpMethod;
import br.com.wdc.framework.api.JsonCodec;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectInput;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import io.swagger.v3.oas.annotations.media.Schema;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;

/**
 * Ends a sign-in with the client's SCRAM proof, and starts a session.
 */
public final class SignIn implements ApiAction<SignIn.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param signedIn the session started, with its tokens
     * @param timing   how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(SignedIn signedIn, ApiTiming timing) {
    }

    private final Credentials credentials;

    public SignIn() {
        this(null);
    }

    private SignIn(Credentials credentials) {
        this.credentials = credentials;
    }

    /** The answer to the challenge. */
    public SignIn withCredentials(Credentials credentials) {
        return new SignIn(credentials);
    }

    public Credentials credentials() {
        return credentials;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code POST /auth/login}, public. */
    public static final class Contract extends ActionContract<SignIn, SignedIn, Outcome> {

        private final ActionBody<Credentials> credentials = body(Credentials.CODEC, Credentials.class,
                "The answer to the challenge: the proof that the client knows the password");

        private Contract() {
            super(HttpMethod.POST, "/auth/login", "session",
                    "Signs in with the proof of a challenge, and opens a session",
                    ActionAnswer.of(SignedIn.CODEC, SignedIn.class), SessionStructs.Error.INVALID_CREDENTIALS,
                    Api.Error.TOO_MANY_REQUESTS);
            describe("The password never travels: the client sends its SCRAM proof over `n=<userName>,r=<nonce>`, and the "
                    + "answer carries the server's signature, for the client to check, and a persistent token, to resume "
                    + "after a restart. A wrong password, an unknown user, or a nonce that is not this user's, was used or "
                    + "expired: `session.INVALID_CREDENTIALS`. After five failures in a row on a user, each attempt waits, "
                    + "from 30 seconds up to 15 minutes, whatever the password (429).");
            markPublic();
            // it gives credentials: a copy is carried out again, and the nonce the first one spent refuses it
            keepNoAnswer();
        }

        @Override
        protected void write(ActionRequest request, SignIn action) {
            request.setBody(credentials, action.credentials());
        }

        @Override
        protected SignIn read(ActionRequest request) {
            return new SignIn()
                    .withCredentials(request.body(credentials));
        }

        @Override
        protected Outcome outcome(ApiReply<SignedIn> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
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
            + "leaves the client")
    public record Credentials(
            @Schema(description = "Who signs in: the login, as sent to the challenge") String userName,
            @Schema(description = "The SCRAM client proof (Base64)") String proof,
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
                Codecs.STRING.write(out, Codecs.required(value.userName, "userName", "the credentials"));
                out.name("proof");
                Codecs.STRING.write(out, Codecs.required(value.proof, "proof", "the credentials"));
                out.name("nonce");
                Codecs.STRING.write(out, Codecs.required(value.nonce, "nonce", "the credentials"));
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
                return new Credentials(Codecs.required(userName, "userName", "the credentials"),
                        Codecs.required(proof, "proof", "the credentials"),
                        Codecs.required(nonce, "nonce", "the credentials"));
            }
        };

    }
}
