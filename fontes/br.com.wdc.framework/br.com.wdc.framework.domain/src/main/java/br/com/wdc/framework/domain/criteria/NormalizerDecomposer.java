package br.com.wdc.framework.domain.criteria;

import java.text.Normalizer;
import java.util.regex.Pattern;

import br.com.wdc.framework.commons.lang.Words.Decomposer;

/**
 * Takes the marks off a text with the JVM's {@code java.text.Normalizer}: its canonical decomposition (NFD), the
 * combining marks ({@code \p{M}}) removed. What a JVM host installs at start
 * ({@code br.com.wdc.framework.commons.lang.Words.useDecomposer(NormalizerDecomposer.INSTANCE)}); the commons' table,
 * which runs where there is no Normalizer, gives the same text.
 */
public enum NormalizerDecomposer implements Decomposer {

    INSTANCE;

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    @Override
    public String unmark(String text) {
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll("");
    }
}
