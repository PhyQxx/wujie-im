package com.wujie.im.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReactionToggleTest {
    @Test
    void aggregateMergeAndOrder() {
        var rows = java.util.List.of(
                new Object[]{1L, 10L, "👍"}, new Object[]{1L, 11L, "👍"}, new Object[]{1L, 12L, "❤️"});
        var out = ReactionService.aggregate(rows);
        assertEquals(2, out.size());
        assertEquals("👍", out.get(0).get("emoji"));
        assertEquals(2, out.get(0).get("count"));
        assertEquals(java.util.List.of(10L, 11L), out.get(0).get("userIds"));
        assertEquals("❤️", out.get(1).get("emoji"));
        assertEquals(1, out.get(1).get("count"));
        assertEquals(java.util.List.of(12L), out.get(1).get("userIds"));
    }

    @Test
    void aggregateSameCountOrdersByEmoji() {
        var rows = java.util.List.of(
                new Object[]{1L, 10L, "🎉"}, new Object[]{1L, 11L, "👍"});
        var out = ReactionService.aggregate(rows);
        assertEquals(2, out.size());
        assertEquals("🎉", out.get(0).get("emoji"));
        assertEquals("👍", out.get(1).get("emoji"));
    }

    @Test
    void aggregateEmptyReturnsEmpty() {
        assertTrue(ReactionService.aggregate(java.util.List.of()).isEmpty());
    }

    @Test
    void emojiWhitelistMatchesFrontendPanel() {
        for (String emoji : new String[]{"👍", "❤️", "😂", "🎉", "😮", "😢"}) {
            assertTrue(ReactionService.isValidEmoji(emoji), emoji);
        }
        assertFalse(ReactionService.isValidEmoji(null));
        assertFalse(ReactionService.isValidEmoji("  "));
        assertFalse(ReactionService.isValidEmoji("🤠"));
        assertFalse(ReactionService.isValidEmoji("<img>"));
    }
}
