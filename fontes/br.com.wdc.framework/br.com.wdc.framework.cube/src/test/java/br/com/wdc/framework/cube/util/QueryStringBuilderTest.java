package br.com.wdc.framework.cube.util;

import static org.junit.Assert.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.cube.CubeIntent;

/** What {@link QueryStringBuilder} writes: RFC 3986's unreserved characters as they are, the rest percent-encoded. */
public class QueryStringBuilderTest {

    private static String write(Map<String, Object> parameters) {
        return new QueryStringBuilder().append(parameters)
                .toString();
    }

    private static Map<String, Object> of(Object... nameValue) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < nameValue.length; i += 2) {
            map.put((String) nameValue[i], nameValue[i + 1]);
        }
        return map;
    }

    @Test
    public void aListOrAnyIterable_givesANameValueForEachValue_inOrder() {
        assertEquals("p=1&p=2&p=3", write(of("p", List.of(1, 2, 3))));
        assertEquals("p=a&p=b", write(of("p", new java.util.LinkedHashSet<>(List.of("a", "b")))));
        assertEquals("p=a&q=1", write(of("p", java.util.Arrays.asList("a", null), "q", 1)));
    }

    @Test
    public void aSpaceIsPercentTwenty_notAPlus() {
        assertEquals("msg=hello%20world", write(of("msg", "hello world")));
    }

    @Test
    public void theUnreservedCharacters_goAsTheyAre_andTheRestIsEncoded() {
        assertEquals("v=aZ09-._~", write(of("v", "aZ09-._~")));
        assertEquals("v=%2A%2B%26%3D%25%2F%3F%23", write(of("v", "*+&=%/?#")));
    }

    @Test
    public void anEmptyValue_isWritten_andReadsBackEmpty() {
        var written = write(of("a", "", "b", "1"));
        assertEquals("a=&b=1", written);
        var intent = new CubeIntent();
        QueryStringParser.parse(intent, written);
        assertEquals("", intent.getParameterValue("a"));
    }

    @Test
    public void whatIsWritten_readsBackTheSame() {
        for (var value : List.of("hello world", "a+b", "x&y=z", "100%", "~tilde*star", "ação", "😀", "")) {
            var intent = new CubeIntent();
            QueryStringParser.parse(intent, write(of("k y", value)));
            assertEquals(value, value, intent.getParameterValue("k y"));
        }
    }

    @Test
    public void anArray_repeatsTheName_primitivesIncluded() {
        assertEquals("n=1&n=2", write(of("n", new int[] { 1, 2 })));
        assertEquals("n=1&n=2", write(of("n", new long[] { 1L, 2L })));
        assertEquals("b=true", write(of("b", new boolean[] { true })));
        assertEquals("s=x&s=y", write(of("s", new String[] { "x", "y" })));
    }
}
