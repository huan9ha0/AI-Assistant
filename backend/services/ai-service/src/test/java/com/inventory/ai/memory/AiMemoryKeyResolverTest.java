package com.inventory.ai.memory;

import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * AI 会话记忆 key 解析与隔离测试。
 */
class AiMemoryKeyResolverTest {

    private final AiMemoryKeyResolver resolver =
            new AiMemoryKeyResolver(new AiMemoryProperties());

    @Test
    void shouldReturnNullForBlankConversationId() {
        assertNull(resolver.validateConversationId(null));
        assertNull(resolver.validateConversationId("   "));
    }

    @Test
    void shouldRejectInvalidConversationId() {
        assertThrows(
                BusinessException.class,
                () -> resolver.validateConversationId("非法 id!")
        );
        assertThrows(
                BusinessException.class,
                () -> resolver.validateConversationId("a".repeat(65))
        );
    }

    @Test
    void shouldIsolateByMerchantAndUser() {
        String merchantA = resolver.resolveKey(7L, 100L, "conv-1");
        String merchantB = resolver.resolveKey(8L, 100L, "conv-1");
        String userB = resolver.resolveKey(7L, 101L, "conv-1");

        assertNotEquals(merchantA, merchantB);
        assertNotEquals(merchantA, userB);
        assertEquals("ai:memory:7:100:conv-1", merchantA);
    }

    @Test
    void shouldUseSysPlaceholderWhenMerchantMissing() {
        assertEquals(
                "ai:memory:sys:100:conv-1",
                resolver.resolveKey(null, 100L, "conv-1")
        );
    }

    @Test
    void shouldRejectWhenUserIdMissing() {
        assertThrows(
                BusinessException.class,
                () -> resolver.resolveKey(1L, null, "conv-1")
        );
    }
}
