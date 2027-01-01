package br.com.wdc.framework.commons.lang;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** The rule of folded text and of words, over the table: as a presentation without a Normalizer runs it. */
public class WordsTest {

    @Test
    public void aTextFolds_withoutItsMarks_inLowerCase() {
        assertSame("the table, until a JVM host installs another", Words.TABLE, Words.decomposer());
        assertEquals("farmacia sao", Words.fold("Farmácia São"));
        assertEquals("strasse", Words.fold("Straße"));
        assertEquals("racao", Words.fold("Ração"));
        assertEquals("aeroe", Words.fold("ÆrØe"));
        assertNull(Words.fold(null));
    }

    @Test
    public void aTextSplits_intoItsFoldedWords() {
        assertEquals(List.of("farmacia", "sao", "jose", "12a"), Words.split("Farmácia São-José 12A"));
        assertEquals(List.of("s", "a"), Words.split("s.a."));
        assertEquals(List.of(), Words.split(" - "));
        assertEquals(List.of(), Words.split(null));
    }

    @Test
    public void eachWordAsked_startsSomeWordOfTheText() {
        assertTrue(Words.matchesText("Ração Premium Cães", "racao"));
        assertTrue(Words.matchesText("Farmácia São José", "farm sao"));
        assertFalse(Words.matchesText("Farmácia São José", "farm porto"));
        assertFalse("no word asked matches nothing", Words.matchesText("Farmácia", " "));
        assertNull(Words.matchesText(null, "x"));
    }

    @Test
    public void aWordOfTheLongestLength_isNoWord() {
        var longest = "a".repeat(Words.MAX_WORD);
        var shorter = "b".repeat(Words.MAX_WORD - 1);
        assertEquals(List.of(shorter, "c"), Words.split(longest + " " + shorter + " c"));
        assertTrue("a text of long words still has words", Words.hasWord(longest));
        assertFalse(Words.hasWord(" .. "));
        assertFalse(Words.hasWord(null));
        assertFalse("only long words asked match nothing", Words.matchesText(longest, longest));
    }
}
