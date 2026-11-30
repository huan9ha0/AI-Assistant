package com.inventory.service;

/**
 * 数据权限服务。
 */
public interface DataPermissionService {

    /**
     * 解析商户列表查询范围，外部商户用户始终覆盖客户端商户条件。
     *
     * @param requestedMerchantId 客户端商户筛选条件
     * @return 最终可信商户筛选条件
     */
    Long resolveMerchantScope(Long requestedMerchantId);

    /**
     * 获取当前外部商户用户的可信商户ID。
     *
     * @return 当前商户ID
     */
    Long requireCurrentMerchantId();

    /**
     * 校验商户私有对象是否属于当前外部商户用户。
     *
     * @param objectMerchantId 业务对象商户ID
     */
    void checkMerchantOwnership(Long objectMerchantId);

    /**
     * 校验销售人员只能访问自己负责的业务对象。
     *
     * @param responsibleId 业务对象负责人ID
     */
    void checkSalesResponsibility(Long responsibleId);
}
