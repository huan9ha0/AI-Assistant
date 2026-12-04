package com.inventory.ai.controller;

import com.inventory.ai.dto.AiDiagnosticsRequestDTO;
import com.inventory.ai.service.AiDiagnosticsService;
import com.inventory.ai.vo.AiDiagnosticsStatusVO;
import com.inventory.common.RequireRole;
import com.inventory.common.Result;
import com.inventory.common.RoleConstants;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理员按需开启正文采集，现成Langfuse负责展示，不自建trace查看器。 */
@RestController
@RequestMapping("/api/ai/diagnostics")
@RequiredArgsConstructor
public class AiDiagnosticsController {
    private final AiDiagnosticsService diagnostics;

    /** 查询诊断平台是否配置以及采集窗口是否有效。 */
    @GetMapping
    @RequireRole(RoleConstants.SYSTEM_ADMIN)
    public Result<AiDiagnosticsStatusVO> status() {
        return Result.ok(diagnostics.status());
    }

    /** 切换采集窗口，关闭只影响后续请求，不删除已保存记录。 */
    @PostMapping
    @RequireRole(RoleConstants.SYSTEM_ADMIN)
    public Result<AiDiagnosticsStatusVO> configure(@Valid @RequestBody AiDiagnosticsRequestDTO request) {
        return Result.ok(diagnostics.configure(request.enabled()));
    }
}
