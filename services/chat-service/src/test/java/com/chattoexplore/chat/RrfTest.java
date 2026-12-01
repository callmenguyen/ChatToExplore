package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class RrfTest {

    @Test
    void mergesRankingsByReciprocalRank() {
        // keyword: 1,2,3 ; semantic: 3,1,4  → 1: 1/61+1/62, 3: 1/63+1/61, 2: 1/62, 4: 1/63
        assertEquals(List.of(1L, 3L, 2L, 4L), Rrf.merge(List.of(List.of(1L, 2L, 3L), List.of(3L, 1L, 4L)), 60, 10));
    }

    @Test
    void cutsToTopKAndBreaksTiesByFirstSeen() {
        assertEquals(List.of(5L, 6L), Rrf.merge(List.of(List.of(5L), List.of(6L)), 60, 2));
        assertEquals(List.of(5L), Rrf.merge(List.of(List.of(5L, 6L), List.of()), 60, 1));
        assertEquals(List.of(), Rrf.merge(List.of(List.of(), List.of()), 60, 5));
    }
}
