package br.com.wdc.framework.cube;

import java.util.Objects;

/**
 * A file the user chose in a view, as the view tells it in an event ({@link FormParam#files}): the id the client gave
 * it, its name, its size in bytes and its media type ({@code ""} when the client knows none). The content stays with
 * the client until a presenter reads it, in a {@link Delivery} it starts with
 * {@link CubeApplication#clientFile}. Name, size and type are the client's word: a presenter may refuse a file by them before reading it,
 * and the read checks the size again.
 */
public record ChosenFile(String id, String name, long size, String type) {

    public ChosenFile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (size < 0) {
            throw new IllegalArgumentException("size " + size);
        }
    }

    /** Whether the type is {@code pattern}: a media type ({@code image/png}) or a family of them ({@code image/*}). */
    public boolean isOfType(String pattern) {
        if (pattern.endsWith("/*")) {
            return this.type.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return this.type.equals(pattern);
    }
}
