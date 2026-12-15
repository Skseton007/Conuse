package com.conuse.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.conuse.browser.core.BookmarkTree;
import com.conuse.browser.core.BookmarkTree.Node;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BookmarkTreeTest {

    private static List<Long> ids(List<Node> nodes) {
        List<Long> out = new ArrayList<>();
        for (Node n : nodes) out.add(n.id);
        return out;
    }

    @Test
    public void foldersComeBeforeTheirContent() {
        List<Node> in = Arrays.asList(new Node(3, 2), new Node(2, 1), new Node(1, 0), new Node(4, 0));
        Set<Long> top = new HashSet<>();
        List<Long> order = ids(BookmarkTree.parentsFirst(in, top));
        assertTrue(order.indexOf(1L) < order.indexOf(2L));
        assertTrue(order.indexOf(2L) < order.indexOf(3L));
        assertEquals(4, order.size());
        assertTrue(top.isEmpty());
    }

    @Test
    public void missingFoldersAndLoopsGoToTop() {
        List<Node> in = Arrays.asList(new Node(5, 99), new Node(6, 7), new Node(7, 6));
        Set<Long> top = new HashSet<>();
        List<Long> order = ids(BookmarkTree.parentsFirst(in, top));
        assertEquals(3, order.size());
        assertTrue(top.containsAll(Arrays.asList(5L, 6L, 7L)));
    }
}
