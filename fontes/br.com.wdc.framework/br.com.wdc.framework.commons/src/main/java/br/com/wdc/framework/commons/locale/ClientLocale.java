package br.com.wdc.framework.commons.locale;

import java.time.DateTimeException;
import java.time.ZoneId;

/**
 * The language and the time zone of a client, as it tells them: a BCP 47 tag ({@code pt-BR}), or several in order of
 * preference as {@code Accept-Language} gives them ({@code pt-BR,pt;q=0.9,en;q=0.5}), and an IANA zone
 * ({@code America/Sao_Paulo}) or an offset ({@code -03:00}); either one {@code null} when it does not say.
 * <p>
 * Both are the client's input, for what it is shown — the language of a text, the day "today" is — and never for
 * what it may do.
 *
 * @param language the language tag, or the tags in order of preference; {@code null} when not told
 * @param timeZone the time zone id; {@code null} when not told
 */
public record ClientLocale(String language, String timeZone) {

    /** A client that told nothing. */
    public static final ClientLocale UNKNOWN = new ClientLocale(null, null);

    /** The longest language or zone taken: longer, it is not told. */
    public static final int MAX_LENGTH = 256;

    public ClientLocale {
        language = clean(language);
        timeZone = clean(timeZone);
    }

    public ClientLocale withLanguage(String language) {
        return new ClientLocale(language, this.timeZone);
    }

    public ClientLocale withTimeZone(String timeZone) {
        return new ClientLocale(this.language, timeZone);
    }

    /** The values of {@code other} where this one tells none. */
    public ClientLocale or(ClientLocale other) {
        return new ClientLocale(language != null ? language : other.language,
                timeZone != null ? timeZone : other.timeZone);
    }

    /** The time zone, or {@code fallback} when it tells none or one that is no zone. */
    public ZoneId zoneOr(ZoneId fallback) {
        if (timeZone == null) {
            return fallback;
        }
        try {
            return ZoneId.of(timeZone);
        } catch (DateTimeException notAZone) {
            return fallback;
        }
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        var trimmed = value.strip();
        return trimmed.isEmpty() || trimmed.length() > MAX_LENGTH ? null : trimmed;
    }
}
