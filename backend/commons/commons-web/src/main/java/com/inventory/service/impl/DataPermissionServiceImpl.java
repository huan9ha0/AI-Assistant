package com.inventory.service.impl;

import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import com.inventory.service.DataPermissionService;

import java.util.Objects;

/** 数据权限服务实现。 */
public class DataPermissionServiceImpl implements DataPermissionService {
    @Override
    public Long resolveMerchantScope(Long requestedMerchantId) {
        return Objects.equals(UserContext.getRoleId(), RoleConstants.MERCHANT_USER) ? requireCurrentMerchantId() : requestedMerchantId;
    }
    @Override
    public Long requireCurrentMerchantId() {
        if (!Objects.equals(UserContext.getRoleId(), RoleConstants.MERCHANT_USER)) {
            throw new BusinessException(ErrorCode.FORBIDDEN.getCode(), "当前操作仅允许外部商户用户执行");
        }
        Long merchantId = UserContext.getMerchantId();
        if (merchantId == null) throw new BusinessException(ErrorCode.FORBIDDEN.getCode(), "当前账号未关联商户");
        return merchantId;
    }
    @Override
    public void checkMerchantOwnership(Long objectMerchantId) {
        if (Objects.equals(UserContext.getRoleId(), RoleConstants.MERCHANT_USER)
                && !Objects.equals(requireCurrentMerchantId(), objectMerchantId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN.getCode(), "无权访问其他商户的数据");
        }
    }
    @Override
    public void checkSalesResponsibility(Long responsibleId) {
        if (Objects.equals(UserContext.getRoleId(), RoleConstants.SALES)
                && !Objects.equals(UserContext.getUserId(), responsibleId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN.getCode(), "无权访问其他销售人员负责的数据");
        }
    }
}
