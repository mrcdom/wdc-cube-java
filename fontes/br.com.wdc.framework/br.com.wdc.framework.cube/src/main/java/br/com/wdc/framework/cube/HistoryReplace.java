package br.com.wdc.framework.cube;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the next address the application publishes does to the history, as the application asked: it takes the place
 * of the current entry ({@link CubeApplication#replaceHistoryEntry}), and of the entries just before it whose place is
 * under {@link #upTo()} ({@link CubeApplication#replaceHistoryEntries}): a record deleted from a dialog over it leaves
 * none of its entries behind. A host with a history takes it once per publication
 * ({@link CubeApplication#takeHistoryReplacement}) and applies it with {@link #entriesBefore}.
 *
 * @param upTo        the place whose entries go too; {@code null} for the current entry alone
 * @param placesUnder the names of the application's places under {@code upTo}, itself among them; none without it
 */
public record HistoryReplace(CubePlace upTo, Set<String> placesUnder) {

    /** The current entry alone. */
    public static final HistoryReplace CURRENT = new HistoryReplace(null, Set.of());

    public HistoryReplace {
        placesUnder = Set.copyOf(Objects.requireNonNull(placesUnder, "placesUnder"));
    }

    /** Whether the address names a place under {@link #upTo()}: its name is the text before its {@code '?'}. */
    public boolean covers(String address) {
        if (address == null || this.placesUnder.isEmpty()) {
            return false;
        }
        var end = address.indexOf('?');
        return this.placesUnder.contains(end < 0 ? address : address.substring(0, end));
    }

    /**
     * How many of the entries before the current one the address takes the place of too: of {@code before}, the first
     * to the last (the one just before the current), those at its end that are under {@link #upTo()}. The address lands
     * on the earliest of them; when it equals the entry before them, the host steps back onto that one instead.
     */
    public int entriesBefore(List<String> before) {
        var count = 0;
        for (var i = before.size() - 1; i >= 0 && this.covers(before.get(i)); i--) {
            count++;
        }
        return count;
    }
}
