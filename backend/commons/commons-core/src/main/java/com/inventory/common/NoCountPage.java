package com.inventory.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 不查询总数的分页结果；Mapper 多取一条，返回时裁剪并标识下一页。
 */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.NONE,
        getterVisibility = JsonAutoDetect.Visibility.NONE,
        isGetterVisibility = JsonAutoDetect.Visibility.NONE,
        setterVisibility = JsonAutoDetect.Visibility.NONE)
public class NoCountPage<T> extends Page<T> {

    private boolean hasMore;

    public NoCountPage(long current, long size) {
        super(current, size, false);
        PageQueryPolicy.validate(getCurrent(), getSize());
    }

    @Override
    public boolean searchCount() {
        return false;
    }

    @Override
    @JsonProperty("records")
    public List<T> getRecords() {
        return super.getRecords();
    }

    @Override
    @JsonProperty("current")
    public long getCurrent() {
        return super.getCurrent();
    }

    @Override
    @JsonProperty("size")
    public long getSize() {
        return super.getSize();
    }

    @JsonProperty("hasMore")
    public boolean isHasMore() {
        return hasMore;
    }

    /**
     * 接收至多 size+1 行，探测行不进入接口结果或本页数量汇总。
     */
    @Override
    public NoCountPage<T> setRecords(List<T> records) {
        hasMore = records.size() > getSize();
        super.setRecords(new ArrayList<>(records.subList(0, (int) Math.min(records.size(), getSize()))));
        return this;
    }

    @Override
    public boolean hasNext() {
        return hasMore;
    }

    /**
     * 实体转 VO 时保留探测结果，避免已裁剪的记录被误认为末页。
     */
    @Override
    public <R> NoCountPage<R> convert(Function<? super T, ? extends R> mapper) {
        NoCountPage<R> converted = new NoCountPage<>(getCurrent(), getSize());
        List<R> records = getRecords().stream().map(mapper).collect(java.util.stream.Collectors.toList());
        converted.setRecords(records);
        converted.hasMore = hasMore;
        return converted;
    }
}
