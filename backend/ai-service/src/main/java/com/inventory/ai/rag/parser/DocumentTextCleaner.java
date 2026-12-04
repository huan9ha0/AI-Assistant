package com.inventory.ai.rag.parser;

import org.springframework.stereotype.Component;

/**
 * 对解析文本执行不改变业务语义的基础清洗。
 *
 * <p>目标是抹平不同来源（Tika、Markdown、不同操作系统）带来的文本差异，
 * 只做"无害化"的字符级归一化，不做任何改写，确保清洗后语义不变。</p>
 */
@Component
public class DocumentTextCleaner {

    /**
     * 清洗单段文本，并做乱码检测。
     *
     * <p>清洗步骤依次为：去 BOM → 统一换行 → 去除控制字符 → 归一化空格 →
     * 规整行内空白 → 折叠多余空行。最后若判定为明显乱码则抛异常，避免脏数据入库。</p>
     *
     * @return 清洗后的文本；输入为 null 或空时返回空串
     * @throws DocumentParseException 文本疑似乱码时抛出
     */
    public String clean(String input) {
        if (input == null || input.isEmpty()) return "";
        // 1. 去掉 UTF-8 BOM，否则它常被当作正文首个字符
        // 2. 统一 \r\n / \r 为 \n，抹平 Windows/Mac/Linux 换行差异
        // 3. 移除控制字符（Cc 类别），但保留换行 \n 和制表符 \t
        // 4. 不间断空格（NBSP）归一化为普通空格
        // 5. 行内连续空格/制表符合并为单个空格
        // 6. 去掉每行首尾的多余空格（" *\n *" → "\n"）
        // 7. 三个及以上连续换行折叠为两个，保持段落之间至多一个空行
        String text = input.replace("﻿", "")
                .replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\p{Cc}&&[^\\n\\t]]", "")
                .replace(' ', ' ')
                .replaceAll("[ \\t]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        if (!text.isBlank() && looksCorrupted(text)) {
            throw new DocumentParseException("提取文本疑似明显乱码");
        }
        return text;
    }

    /**
     * 判断文本是否明显乱码。
     *
     * <p>统计两类坏字符：替换符 U+FFFD（解码失败的特征）和非法字节
     * （0x00 以及 0x80~0x9F 区间的字节，正常文本几乎不该出现）。
     * 数量超过"3 个或总长度的 1%"两者中的较大值即判定为乱码。</p>
     */
    private boolean looksCorrupted(String text) {
        long replacement = text.chars().filter(c -> c == 0xFFFD).count();
        long suspicious = text.chars().filter(c -> c == 0 || (c >= 0x80 && c <= 0x9F)).count();
        return replacement + suspicious > Math.max(3, text.length() / 100);
    }
}
