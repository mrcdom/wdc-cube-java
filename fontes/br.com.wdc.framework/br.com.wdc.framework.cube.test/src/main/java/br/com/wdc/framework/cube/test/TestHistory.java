package br.com.wdc.framework.cube.test;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.framework.cube.HistoryReplace;

/**
 * The history of an application under test, as a browser keeps it: the entries, the current one, and what each
 * publication did. An address published that is the current entry's is no change. One published to replace takes the
 * current entry's place, and that of the entries just before it under the place the application named
 * ({@code flipReplacing(upTo)}), or goes back to the entry before them when it is that address; any other is a new
 * entry, and the entries after the current one are gone.
 */
public final class TestHistory {

    /** What a publication or a step back did to the history. */
    public enum Step {
        /** A new entry. */
        PUSH,
        /** The current entry's address changed; replacing entries before it too, the earliest is current. */
        REPLACE,
        /** Back to an entry before. */
        BACK
    }

    /** A change of the history: what it did and the address it left current. */
    public record Change(Step step, String address) {
    }

    private final List<String> entries = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();
    private int current = -1;

    /** The address now; {@code null} before any. */
    public synchronized String current() {
        return this.current < 0 ? null : this.entries.get(this.current);
    }

    /** The entries, the first to the last, the current one among them. */
    public synchronized List<String> entries() {
        return List.copyOf(this.entries);
    }

    /** The index of the current entry; {@code -1} before any. */
    public synchronized int currentIndex() {
        return this.current;
    }

    /** What each publication and step back did, in order; the start is none. */
    public synchronized List<Change> changes() {
        return List.copyOf(this.changes);
    }

    /** Forgets the changes so far; the entries stay. */
    public synchronized void clearChanges() {
        this.changes.clear();
    }

    /** The addresses before the current entry a browser keeps in the entry's state: the bridges' trail. */
    static final int TRAIL = 32;

    synchronized void start(String address) {
        this.entries.clear();
        this.changes.clear();
        this.entries.add(address);
        this.current = 0;
    }

    synchronized String stepBack() {
        if (this.current < 1) {
            throw new AssertionError("The history is at its first entry: there is no entry to go back to");
        }
        this.current--;
        var address = this.entries.get(this.current);
        this.changes.add(new Change(Step.BACK, address));
        return address;
    }

    synchronized void publish(String address, HistoryReplace replace) {
        if (address.equals(this.current())) {
            return;
        }
        if (this.current < 0) {
            this.entries.add(address);
            this.current = 0;
            this.changes.add(new Change(Step.PUSH, address));
        } else if (replace != null) {
            // the current entry, and those just before it under the place the application named: the address lands on
            // the earliest, or steps back onto the entry before them when it is that one; the entries after stay, as
            // a browser keeps them for Forward. A browser knows only the TRAIL addresses before its current entry (they
            // ride in its state), and so does this history: past them it goes no further back
            var known = Math.max(0, this.current - TRAIL);
            var landing = this.current - replace.entriesBefore(this.entries.subList(known, this.current));
            if (landing > known && address.equals(this.entries.get(landing - 1))) {
                this.current = landing - 1;
                this.changes.add(new Change(Step.BACK, address));
            } else {
                this.current = landing;
                this.entries.set(this.current, address);
                this.changes.add(new Change(Step.REPLACE, address));
            }
        } else {
            this.entries.subList(this.current + 1, this.entries.size())
                    .clear();
            this.entries.add(address);
            this.current++;
            this.changes.add(new Change(Step.PUSH, address));
        }
    }
}
