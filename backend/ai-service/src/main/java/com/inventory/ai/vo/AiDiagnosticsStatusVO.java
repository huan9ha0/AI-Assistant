package com.inventory.ai.vo;

import java.time.Instant;

/** 管理员诊断开关状态，不向浏览器返回任何凭据。 */
public record AiDiagnosticsStatusVO(boolean configured, boolean enabled, Instant expiresAt, String platformUrl) {
}
