package com.inventory.ai.controller;

import com.inventory.ai.service.KnowledgeService;
import com.inventory.common.Result;
import com.inventory.common.RequireRole;
import com.inventory.common.RoleConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/knowledge")
@RequiredArgsConstructor
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    /**
     * 扫描固定知识目录并全量重建索引。
     */
    @PostMapping("/rebuild")
    @RequireRole(RoleConstants.SYSTEM_ADMIN)
    public Result<Integer> rebuild() {
        return Result.ok(knowledgeService.rebuildKnowledgeBase());
    }
}
