package com.conuse.channels;

import static org.junit.Assert.assertEquals;

import com.conuse.channels.core.ForwardPlan;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ForwardPlanTest {

    private static ForwardPlan.Item item(int id, long group, int reply) {
        return new ForwardPlan.Item(id, group, reply);
    }

    @Test
    public void atMostHundredPerStepAndAlbumsAreNotCut() {
        List<ForwardPlan.Item> items = new ArrayList<>();
        for (int i = 1; i <= 98; i++) items.add(item(i, 0, 0));
        for (int i = 99; i <= 103; i++) items.add(item(i, 7, 0));
        List<ForwardPlan.Step> steps = ForwardPlan.steps(items);
        assertEquals(2, steps.size());
        assertEquals(98, steps.get(0).ids.size());
        assertEquals(Arrays.asList(99, 100, 101, 102, 103), steps.get(1).ids);
    }

    @Test
    public void answerInTheSameRequestStaysAndAnEarlierOneGoesAlone() {
        List<ForwardPlan.Item> items = new ArrayList<>();
        for (int i = 1; i <= 100; i++) items.add(item(i, 0, i == 2 ? 1 : 0));
        items.add(item(101, 0, 0));
        items.add(item(102, 0, 5));
        items.add(item(103, 0, 999));
        List<ForwardPlan.Step> steps = ForwardPlan.steps(items);
        assertEquals(100, steps.get(0).ids.size());
        assertEquals(Arrays.asList(101), steps.get(1).ids);
        assertEquals(Arrays.asList(102), steps.get(2).ids);
        assertEquals(5, steps.get(2).replyTo);
        assertEquals(Arrays.asList(103), steps.get(3).ids);
        assertEquals(0, steps.get(3).replyTo);
    }
}
