package br.com.wdc.framework.cube.test;

import java.util.ArrayList;
import java.util.List;

/**
 * The history of an application under test, as a browser keeps it: the entries, the current one, and what each
 * publication did. An address published that is the current entry's is no change. One published to replace takes the
 * current entry's place, or goes back to the entry before when it is that address; any other is a new entry, and the
 * entries after the current one are gone.
 */
public final class TestHistory {

    /** What a publication or a step back did to the history. */
    public enum Step {
        /** A new entry. */
        PUSH,
        /** The current entry's address changed. */
        REPLACE,
        /** Back to the entry before. */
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

    synchronized void publish(String address, boolean replace) {
        if (address.equals(this.current())) {
            return;
        }
        if (this.current < 0) {
            this.entries.add(address);
            this.current = 0;
            this.changes.add(new Change(Step.PUSH, address));
        } else if (replace && this.current > 0 && address.equals(this.entries.get(this.current - 1))) {
            this.current--;
            this.changes.add(new Change(Step.BACK, address));
        } else if (replace) {
            this.entries.set(this.current, address);
            this.changes.add(new Change(Step.REPLACE, address));
        } else {
            this.entries.subList(this.current + 1, this.entries.size())
                    .clear();
            this.entries.add(address);
            this.current++;
            this.changes.add(new Change(Step.PUSH, address));
        }
    }
}
