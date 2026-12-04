package com.inventory.ai.admission;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** AI 容量账本的主链路测试。 */
@ExtendWith(MockitoExtension.class)
class AiCapacityServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private SetOperations<String, String> setOperations;

    private AiCapacityService service;

    @BeforeEach
    void setUp() {
        service = new AiCapacityService(stringRedisTemplate, new AiAdmissionProperties());
    }

    @Test
    void shouldManageUserAndAcquireCapacity() {
        when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.add("ai:admission:{inventory}:users", "1")).thenReturn(1L);
        when(stringRedisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), anyString(), anyString()
        )).thenReturn(1L);

        assertTrue(service.tryEnterUser(1L));
        assertTrue(service.tryAcquire(3));
        service.release(3);
        service.leaveUser(1L);

        verify(setOperations).remove("ai:admission:{inventory}:users", "1");
    }

    @Test
    void shouldRejectWhenCapacityIsInsufficient() {
        when(stringRedisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), anyString(), anyString()
        )).thenReturn(0L);

        assertFalse(service.tryAcquire(1));
    }
}
