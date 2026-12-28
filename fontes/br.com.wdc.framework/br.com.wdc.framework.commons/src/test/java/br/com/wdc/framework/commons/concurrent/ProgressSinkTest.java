package br.com.wdc.framework.commons.concurrent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

public class ProgressSinkTest {

    @Test
    public void none_dropsEveryReport_andIsAlwaysWanted() {
        ProgressSink<String> none = ProgressSink.none();
        none.report("anything");
        assertTrue(none.wanted());
    }

    @Test
    public void from_turnsEachReport_andIsWantedWhileTheTargetIs() {
        var reports = new ArrayList<Integer>();
        var wanted = new AtomicBoolean(true);
        var target = new ProgressSink<Integer>() {
            @Override
            public void report(Integer value) {
                reports.add(value);
            }

            @Override
            public boolean wanted() {
                return wanted.get();
            }
        };
        ProgressSink<String> texts = target.from(String::length);
        texts.report("abc");
        texts.report("de");
        assertEquals(List.of(3, 2), reports);
        assertTrue(texts.wanted());
        wanted.set(false);
        assertFalse(texts.wanted());
    }

}
