package com.inventory.ai.dto;

import jakarta.validation.constraints.NotNull;

/** 开启后自动十分钟过期，防止忘记关闭正文采集。 */
public record AiDiagnosticsRequestDTO(@NotNull(message = "请选择是否开启诊断") Boolean enabled) {
}
