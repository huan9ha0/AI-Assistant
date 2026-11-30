package com.inventory.common.pagination;

import lombok.Data;

import java.util.List;

@Data
public class CursorPageVO<T> {

    private List<T> records;

    private Boolean hasMore;

    private String nextCreateTime;

    private Long nextId;
}
