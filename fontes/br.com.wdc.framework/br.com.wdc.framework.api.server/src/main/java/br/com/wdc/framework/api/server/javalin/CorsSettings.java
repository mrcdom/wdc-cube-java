package br.com.wdc.framework.api.server.javalin;

import java.util.List;
import java.util.Objects;

/**
 * Who may read a server's answers from a page of another origin ({@link Cors}).
 *
 * @param allowAll         any origin may read them ({@code Access-Control-Allow-Origin: *}), and none with credentials
 * @param allowedHosts     the other origins allowed, each as {@link Cors} reads them: {@code scheme://host[:port]}, a
 *                         host alone for https, {@code *.example.org} for its subdomains on https at the default port
 * @param allowCredentials whether an allowed origin may send cookies and the {@code Authorization} header
 * @throws IllegalArgumentException for {@code allowAll} with {@code allowCredentials}, a wildcard that is not for https
 *                                  or writes a port, and an entry that is no origin, saying why
 */
public record CorsSettings(boolean allowAll, List<String> allowedHosts, boolean allowCredentials) {

    public CorsSettings {
        allowedHosts = List.copyOf(Objects.requireNonNull(allowedHosts, "allowedHosts"));
        if (allowAll && allowCredentials) {
            throw new IllegalArgumentException(
                    "allowAll does not combine with allowCredentials: any site's page could act as the user");
        }
        for (var entry : allowedHosts) {
            var refusal = Cors.refusalOf(entry);
            if (refusal != null) {
                throw new IllegalArgumentException(refusal);
            }
        }
    }
}
