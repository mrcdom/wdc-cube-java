package br.com.wdc.framework.api.server;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import br.com.wdc.framework.commons.locale.ClientLocale;

/**
 * The languages the server answers in and its defaults: what makes, of the language and time zone a client tells
 * ({@code Accept-Language} and {@value br.com.wdc.framework.api.Api#TIME_ZONE_HEADER} over REST, the application's
 * locale in the same process), those an action is run with ({@link ApiContext#locale()}).
 * <ul>
 * <li>The language is the first of the client's, in order of preference ({@code q}), that the server answers in — the
 * same tag, or else one of the same language ({@code pt} or {@code pt-PT} is {@code pt-BR}) —, or else the first the
 * server lists, its default. A server that lists none takes the client's first tag as it is.</li>
 * <li>The time zone is the client's when it is one, or else the server's.</li>
 * </ul>
 * The values are the client's input, for what the action shows: never for what it may do.
 */
public final class ApiLocales {

    /** Languages as the client tells them, {@code en-US} when it tells none; the system's zone and clock. */
    public static final ApiLocales DEFAULT = new ApiLocales(List.of(), "en-US", ZoneId.systemDefault(),
            Clock.systemUTC());

    private final List<String> languages;
    private final String defaultLanguage;
    private final ZoneId defaultZone;
    private final Clock clock;

    private ApiLocales(List<String> languages, String defaultLanguage, ZoneId defaultZone, Clock clock) {
        this.languages = List.copyOf(languages);
        this.defaultLanguage = Objects.requireNonNull(defaultLanguage, "defaultLanguage");
        this.defaultZone = Objects.requireNonNull(defaultZone, "defaultZone");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The languages the server answers in, the default first. */
    public static ApiLocales of(String defaultLanguage, String... others) {
        var all = new ArrayList<String>();
        all.add(defaultLanguage);
        for (var other : others) {
            if (all.stream().noneMatch(other::equalsIgnoreCase)) {
                all.add(other);
            }
        }
        return new ApiLocales(all, defaultLanguage, DEFAULT.defaultZone, DEFAULT.clock);
    }

    /** The time zone of a client that tells none, or one that is no zone. */
    public ApiLocales withTimeZone(ZoneId zone) {
        return new ApiLocales(languages, defaultLanguage, zone, clock);
    }

    /** The clock of "now" ({@code Clock.fixed(...)} in a test); each call's is it in the client's zone. */
    public ApiLocales withClock(Clock clock) {
        return new ApiLocales(languages, defaultLanguage, defaultZone, clock);
    }

    public List<String> languages() {
        return languages;
    }

    public ZoneId defaultZone() {
        return defaultZone;
    }

    /** What an action is run with, of what the client told: a language and a zone, always both. */
    public ClientLocale resolve(ClientLocale told) {
        var client = told == null ? ClientLocale.UNKNOWN : told;
        return new ClientLocale(languageOf(client.language()), client.zoneOr(defaultZone)
                .getId());
    }

    /** The clock of a call in {@code locale}'s zone. */
    public Clock clockOf(ClientLocale locale) {
        return clock.withZone(locale.zoneOr(defaultZone));
    }

    private String languageOf(String told) {
        var wanted = parseAcceptLanguage(told);
        if (languages.isEmpty()) {
            return wanted.isEmpty() ? defaultLanguage : wanted.get(0);
        }
        for (var tag : wanted) {
            for (var known : languages) {
                if (known.equalsIgnoreCase(tag)) {
                    return known;
                }
            }
            var base = baseOf(tag);
            for (var known : languages) {
                if (baseOf(known).equals(base)) {
                    return known;
                }
            }
        }
        return defaultLanguage;
    }

    private static String baseOf(String tag) {
        var dash = tag.indexOf('-');
        return (dash < 0 ? tag : tag.substring(0, dash)).toLowerCase(Locale.ROOT);
    }

    /**
     * The tags of an {@code Accept-Language} value, most preferred first: by {@code q} (1 when absent), in the order
     * given when equal. A tag with {@code q=0}, {@code *}, or one that is no tag is left out; {@code null} is none.
     */
    public static List<String> parseAcceptLanguage(String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        record Ranked(String tag, double q, int order) {
        }
        var ranked = new ArrayList<Ranked>();
        var items = header.split(",");
        for (int i = 0; i < items.length; i++) {
            var parts = items[i].split(";");
            var tag = parts[0].strip();
            if (tag.isEmpty() || tag.equals("*") || !tag.matches("[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*")) {
                continue;
            }
            double q = 1;
            for (int p = 1; p < parts.length; p++) {
                var param = parts[p].strip();
                if (param.startsWith("q=")) {
                    try {
                        q = Double.parseDouble(param.substring(2)
                                .strip());
                    } catch (NumberFormatException notANumber) {
                        q = 0;
                    }
                }
            }
            if (q > 0 && q <= 1) {
                ranked.add(new Ranked(tag, q, i));
            }
        }
        ranked.sort(Comparator.comparingDouble((Ranked r) -> -r.q())
                .thenComparingInt(Ranked::order));
        return ranked.stream()
                .map(Ranked::tag)
                .toList();
    }
}
