package com.inventory.ai.admission;

import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * AI 对话 Redis 容量账本。
 *
 * <p>仅维护剩余容量字符串和处理中用户集合。容量申请、初始化及扣减由 Lua 原子完成，
 * 防止多个实例同时占用最后的容量。</p>
 */
@Slf4j
@Service
@EnableConfigurationProperties(AiAdmissionProperties.class)
public class AiCapacityService {

    private static final long ACQUIRED = 1L;
    private static final long INSUFFICIENT = 0L;
    private static final long INVALID_STATE = -1L;

    private static final DefaultRedisScript<Long> ACQUIRE_SCRIPT = new DefaultRedisScript<>("""
            local available = redis.call('GET', KEYS[1])
            local capacity = tonumber(ARGV[2])
            local weight = tonumber(ARGV[1])
            if not capacity or capacity <= 0 or not weight or weight <= 0 then
                return -1
            end
            if not available then
                available = capacity
                redis.call('SET', KEYS[1], available)
            else
                available = tonumber(available)
            end
            if not available or available < 0 or available > capacity then
                return -1
            end
            if available < weight then
                return 0
            end
            redis.call('DECRBY', KEYS[1], weight)
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            local available = redis.call('GET', KEYS[1])
            local capacity = tonumber(ARGV[2])
            local weight = tonumber(ARGV[1])
            if not available or not capacity or capacity <= 0 or not weight or weight <= 0 then
                return -1
            end
            available = tonumber(available)
            if not available or available < 0 or available > capacity then
                return -1
            end
            if available + weight > capacity then
                return 0
            end
            redis.call('INCRBY', KEYS[1], weight)
            return 1
            """, Long.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final AiAdmissionProperties properties;

    public AiCapacityService(StringRedisTemplate stringRedisTemplate,
                             AiAdmissionProperties properties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.properties = properties;
    }

    /**
     * 尝试将用户标记为正在处理 AI 请求。
     *
     * @param userId 可信登录用户 ID
     * @return true 表示本次成功进入，false 表示已有请求
     */
    public boolean tryEnterUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("登录用户ID不能为空");
        }
        try {
            Long added = stringRedisTemplate.opsForSet().add(usersKey(), String.valueOf(userId));
            if (added == null) {
                throw redisUnavailable("加入处理中用户集合未返回结果", null);
            }
            return added > 0;
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw redisUnavailable("加入处理中用户集合失败", exception);
        }
    }

    /**
     * 移除已结束 AI 请求的用户标记。清理失败只记录告警，不能覆盖既有回答或异常。
     */
    public void leaveUser(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            stringRedisTemplate.opsForSet().remove(usersKey(), String.valueOf(userId));
        } catch (RuntimeException exception) {
            log.error("移除AI处理中用户失败，用户ID={}", userId, exception);
        }
    }

    /**
     * 尝试申请指定容量，容量不足时返回 false；Redis 异常时失败关闭。
     */
    public boolean tryAcquire(int weight) {
        if (weight <= 0) {
            throw new IllegalArgumentException("AI容量权重必须大于0");
        }
        try {
            Long result = stringRedisTemplate.execute(
                    ACQUIRE_SCRIPT,
                    List.of(availableKey()),
                    String.valueOf(weight),
                    String.valueOf(properties.getCapacity())
            );
            if (result == null || result == INVALID_STATE) {
                throw redisUnavailable("AI可用容量数据异常", null);
            }
            if (result == ACQUIRED) {
                return true;
            }
            if (result == INSUFFICIENT) {
                return false;
            }
            throw redisUnavailable("AI可用容量脚本返回异常", null);
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw redisUnavailable("申请AI容量失败", exception);
        }
    }

    /**
     * 归还已成功申请的容量。账本异常不重复加回，并记录告警供人工恢复。
     */
    public void release(int weight) {
        if (weight <= 0) {
            throw new IllegalArgumentException("AI容量权重必须大于0");
        }
        try {
            Long result = stringRedisTemplate.execute(
                    RELEASE_SCRIPT,
                    List.of(availableKey()),
                    String.valueOf(weight),
                    String.valueOf(properties.getCapacity())
            );
            if (result == null || result != ACQUIRED) {
                log.error("归还AI容量失败，权重={}，脚本结果={}，需人工核查账本", weight, result);
            }
        } catch (RuntimeException exception) {
            log.error("归还AI容量异常，权重={}，需人工核查账本", weight, exception);
        }
    }

    /** 返回可用容量 key。 */
    String availableKey() {
        return "ai:admission:{" + properties.getScope() + "}:available";
    }

    /** 返回处理中用户集合 key。 */
    String usersKey() {
        return "ai:admission:{" + properties.getScope() + "}:users";
    }

    /** 将 Redis 异常转换为稳定的 AI 服务不可用响应。 */
    private BusinessException redisUnavailable(String message, RuntimeException cause) {
        if (cause != null) {
            log.warn("{}", message, cause);
        } else {
            log.warn("{}", message);
        }
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE.getCode(), "AI服务暂时不可用，请稍后重试");
    }
}
