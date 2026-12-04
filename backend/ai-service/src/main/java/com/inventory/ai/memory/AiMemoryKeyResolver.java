package com.inventory.ai.memory;

import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * AI 会话记忆 key 解析器。
 *
 * <p>只允许白名单格式的会话 ID，并由服务端可信身份拼接完整 Redis key，
 * 保证跨用户、跨商户隔离：{@code keyPrefix:merchantId或sys:userId:conversationId}。</p>
 */
@Component
@EnableConfigurationProperties(AiMemoryProperties.class)
public class AiMemoryKeyResolver {

    /** 会话 ID 白名单：1～64 位字母、数字或连字符，防 key 注入与超长 key。 */
    private static final Pattern CONVERSATION_ID_PATTERN =
            Pattern.compile("^[A-Za-z0-9-]{1,64}$");

    private final AiMemoryProperties properties;

    public AiMemoryKeyResolver(AiMemoryProperties properties) {
        this.properties = properties;
    }

    /**
     * 校验会话 ID；空白返回 null（由调用方决定生成一次性会话），非法抛业务异常。
     *
     * @param conversationId 客户端传入的会话 ID
     * @return 校验通过的会话 ID，或 null
     */
    public String validateConversationId(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return null;
        }
        if (!CONVERSATION_ID_PATTERN.matcher(conversationId).matches()) {
            throw new BusinessException(
                    ErrorCode.PARAM_ERROR.getCode(),
                    "会话ID格式不合法"
            );
        }
        return conversationId;
    }

    /**
     * 用可信身份拼接完整记忆 key；系统级用户商户为空时使用 sys 占位。
     *
     * @param merchantId     商户 ID，可为 null
     * @param userId         用户 ID，由拦截器保证非空
     * @param conversationId 已校验的会话 ID
     * @return 完整 Redis key
     */
    public String resolveKey(Long merchantId, Long userId, String conversationId) {
        if (userId == null) {
            throw new BusinessException(
                    ErrorCode.PARAM_ERROR.getCode(),
                    "用户身份缺失，无法建立会话记忆"
            );
        }
        String merchantPart = merchantId == null ? "sys" : String.valueOf(merchantId);
        return properties.getKeyPrefix() + ":" + merchantPart + ":" + userId + ":" + conversationId;
    }
}
