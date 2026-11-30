package com.inventory.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.ParameterUtils;
import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.DialectModel;
import com.inventory.common.NoCountPage;
import com.inventory.common.PageQueryPolicy;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import java.sql.SQLException;

/** 禁用分页总数查询，并为无总数分页多取一条记录。 */
public class BoundedPaginationInnerInterceptor extends PaginationInnerInterceptor {

    public BoundedPaginationInnerInterceptor() {
        super(DbType.MYSQL);
    }

    @Override
    public boolean willDoQuery(Executor executor, MappedStatement ms, Object parameter, RowBounds rowBounds,
                               ResultHandler resultHandler, BoundSql boundSql) throws SQLException {
        ParameterUtils.findPage(parameter).ifPresent(page -> PageQueryPolicy.validate(page.getCurrent(), page.getSize()));
        return true;
    }

    @Override
    public void beforeQuery(Executor executor, MappedStatement ms, Object parameter, RowBounds rowBounds,
                            ResultHandler resultHandler, BoundSql boundSql) throws SQLException {
        IPage<?> page = ParameterUtils.findPage(parameter).orElse(null);
        if (!(page instanceof NoCountPage<?>)) {
            super.beforeQuery(executor, ms, parameter, rowBounds, resultHandler, boundSql);
            return;
        }
        PageQueryPolicy.validate(page.getCurrent(), page.getSize());
        String sql = page.orders().isEmpty() ? boundSql.getSql() : concatOrderBy(boundSql.getSql(), page.orders());
        DialectModel model = findIDialect(executor).buildPaginationSql(sql, page.offset(), page.getSize() + 1);
        PluginUtils.MPBoundSql mpBoundSql = PluginUtils.mpBoundSql(boundSql);
        var mappings = mpBoundSql.parameterMappings();
        model.consumers(mappings, ms.getConfiguration(), mpBoundSql.additionalParameters());
        mpBoundSql.sql(model.getDialectSql());
        mpBoundSql.parameterMappings(mappings);
    }
}
