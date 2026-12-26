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

/**
 * Starts a user's SCRAM-SHA-256 sign-in: a single-use nonce, the salt and the iterations.
 */
public final class SignInChallenge implements ApiAction<SignInChallenge.Outcome> {

    /** How it goes over REST. */
    public static final Contract CONTRACT = new Contract();

    /**
     * What it answers.
     *
     * @param challenge the challenge to answer
     * @param timing    how long the server took to carry it out, and the call as a whole
     */
    public record Outcome(Challenge challenge, ApiTiming timing) {
    }

    private final UserName user;

    public SignInChallenge() {
        this(null);
    }

    private SignInChallenge(UserName user) {
        this.user = user;
    }

    /** Who signs in. */
    public SignInChallenge withUser(UserName user) {
        return new SignInChallenge(user);
    }

    public UserName user() {
        return user;
    }

    @Override
    public Contract contract() {
        return CONTRACT;
    }

    /** {@code POST /auth/challenge}, public. */
    public static final class Contract extends ActionContract<SignInChallenge, Challenge, Outcome> {

        private final ActionBody<UserName> user = body(UserName.CODEC, UserName.class, "Who signs in");

        private Contract() {
            super(HttpMethod.POST, "/auth/challenge", "session",
                    "The challenge of a sign-in: a nonce, and the salt and iterations of the user's verifier",
                    ActionAnswer.of(Challenge.CODEC, Challenge.class), Api.Error.TOO_MANY_REQUESTS);
            describe("SCRAM-SHA-256 (RFC 5802, RFC 7677). The nonce is single use, for this user only. An unknown user "
                    + "gets made-up parameters, the same every time. Limited per client address and minute (429, with "
                    + "`Retry-After`).");
            markPublic();
        }

        @Override
        protected void write(ActionRequest request, SignInChallenge action) {
            request.setBody(user, action.user());
        }

        @Override
        protected SignInChallenge read(ActionRequest request) {
            return new SignInChallenge()
                    .withUser(request.body(user));
        }

        @Override
        protected Outcome outcome(ApiReply<Challenge> reply) {
            return new Outcome(reply.body(), reply.timing());
        }
    }

    /**
     * The server's challenge for a user's SCRAM-SHA-256 sign-in: a single-use nonce and the
     * parameters of the user's verifier, so the client derives the same key. An unknown user gets made-up parameters,
     * the same every time.
     *
     * @param nonce the single-use nonce
     * @param salt the salt of the verifier, in Base64
     * @param iterations the iterations of the verifier
     * @param expiresAt when the nonce expires, ISO-8601 (UTC)
     */
    @Schema(description = "The server's challenge for a user's SCRAM-SHA-256 sign-in: a single-use nonce and the "
            + "parameters of the user's verifier, so the client derives the same key. An unknown user gets made-up "
            + "parameters, the same every time")
    public record Challenge(
            @Schema(description = "The nonce of this attempt, good once and for a minute") String nonce,
            @Schema(description = "The salt of the user's verifier (Base64)") String salt,
            @Schema(description = "The PBKDF2 iterations of the user's verifier") Integer iterations,
            @Schema(description = "When the nonce expires (ISO-8601, UTC)") String expiresAt) {

        public static final JsonCodec<Challenge> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, Challenge value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("nonce");
                Codecs.STRING.write(out, value.nonce);
                out.name("salt");
                Codecs.STRING.write(out, value.salt);
                out.name("iterations");
                Codecs.INT.write(out, value.iterations);
                out.name("expiresAt");
                Codecs.STRING.write(out, value.expiresAt);
                out.endObject();
            }

            @Override
            public Challenge read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String nonce = null;
                String salt = null;
                Integer iterations = null;
                String expiresAt = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "nonce" -> nonce = Codecs.STRING.read(in);
                        case "salt" -> salt = Codecs.STRING.read(in);
                        case "iterations" -> iterations = Codecs.INT.read(in);
                        case "expiresAt" -> expiresAt = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new Challenge(nonce, salt, iterations, expiresAt);
            }
        };

    }

    /**
     * Who a sign-in is for, in a request body.
     *
     * @param userName the user's login
     */
    @Schema(description = "Who a sign-in is for, in a request body")
    public record UserName(
            @Schema(description = "The user's login") String userName) {

        public static final JsonCodec<UserName> CODEC = new JsonCodec<>() {
            @Override
            public void write(ExtensibleObjectOutput out, UserName value) {
                if (value == null) {
                    out.nullValue();
                    return;
                }
                out.beginObject();
                out.name("userName");
                Codecs.STRING.write(out, Codecs.required(value.userName, "userName", "who signs in"));
                out.endObject();
            }

            @Override
            public UserName read(ExtensibleObjectInput in) {
                if (Codecs.isNull(in)) {
                    return null;
                }
                String userName = null;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "userName" -> userName = Codecs.STRING.read(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                return new UserName(Codecs.required(userName, "userName", "who signs in"));
            }
        };

    }
}
