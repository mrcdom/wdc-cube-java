package br.com.wdc.framework.domain.criteria;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/** The rule a presentation runs is the one the database's functions are written from. */
public class WordsRuleTest {

    @Test
    public void loadingTheCriteriasRule_installsTheJvmsNormalizer() {
        assertEquals("farmacia sao", Words.fold("Farmácia São"));
        assertSame(NormalizerDecomposer.INSTANCE, br.com.wdc.framework.commons.lang.Words.decomposer());
    }

    @Test
    public void aWordsCharacter_isThePatternTheSqlIsWrittenFrom_forEveryCodePoint() {
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (cp <= 0xFFFF && Character.isSurrogate((char) cp)) {
                continue;
            }
            var text = new String(Character.toChars(cp));
            assertEquals("U+" + Integer.toHexString(cp), Words.WORD_CHARACTER.matcher(text)
                    .matches(), br.com.wdc.framework.commons.lang.Words.isWordCharacter(cp));
        }
    }

    @Test
    public void theNormalizer_andTheTable_foldAlike() {
        var text = "Ångström, Façade, Ελληνικά, Straße, 한국어, ǅemal";
        assertEquals(NormalizerDecomposer.INSTANCE.unmark(text), br.com.wdc.framework.commons.lang.Words.TABLE
                .unmark(text));
    }
}
