package com.inventory.ai.config;

import com.inventory.common.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

/**
 * AI Tool调用审计切面。
 *
 * 只记录工具名、角色、结果和耗时，不记录用户原文、完整参数和敏感信息。
 */
@Slf4j
@Aspect
@Component
public class AiToolAuditAspect {

    @Around("@annotation(tool)")
    public Object audit(
            ProceedingJoinPoint joinPoint,
            Tool tool
    ) throws Throwable {
        long startTime = System.currentTimeMillis();
        Long roleId = UserContext.getRoleId();

        try {
            Object result = joinPoint.proceed();

            log.info(
                    "AI Tool调用成功，工具：{}，角色：{}，耗时：{}ms",
                    tool.name(),
                    roleId,
                    System.currentTimeMillis() - startTime
            );
            return result;
        } catch (Throwable exception) {
            log.warn(
                    "AI Tool调用失败，工具：{}，角色：{}，耗时：{}ms，异常类型：{}",
                    tool.name(),
                    roleId,
                    System.currentTimeMillis() - startTime,
                    exception.getClass().getSimpleName()
            );
            throw exception;
        }
    }
}
