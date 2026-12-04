package com.inventory.ai.rag.parser;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepeatedPageMarginDetectorTest {
    @Test
    void shouldMarkRepeatedTopAndBottomBlocksAcrossPages() {
        List<ParsedBlock> blocks = new ArrayList<>();
        for (int page = 1; page <= 4; page++) {
            blocks.add(block("库存系统使用手册", page));
            blocks.add(block("第 " + page + " 章", page));
            blocks.add(block("本页不同的正文 " + page, page));
            blocks.add(block("第 " + page + " 页", page));
        }
        List<ParsedBlock> result = new RepeatedPageMarginDetector(0.6).mark(blocks);
        assertEquals(4, result.stream().filter(block -> block.getType() == ParsedBlockType.PAGE_HEADER).count());
        assertEquals(4, result.stream().filter(block -> block.getType() == ParsedBlockType.PAGE_FOOTER).count());
    }

    private ParsedBlock block(String text, int page) {
        return ParsedBlock.builder().type(ParsedBlockType.PARAGRAPH).text(text).pageNumber(page).build();
    }
}
