package com.inventory.ai.evaluation;

/** 知识切片的稳定业务定位键。 */
record RagChunkKey(String source, int chunkIndex) {
    RagChunkKey {
        if (source == null || source.isBlank() || chunkIndex < 0) {
            throw new IllegalArgumentException("chunk键不合法");
        }
    }
}
