package com.pcbqms.reporting.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.pcbqms.common.tenancy.TenantContext;
import com.pcbqms.workorder.domain.WorkOrder;
import com.pcbqms.workorder.infrastructure.persistence.WorkOrderMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScrapMaterialAreaServiceTest {
    @Mock private WorkOrderMapper workOrderMapper;

    @AfterEach
    void clearTenant() { TenantContext.clear(); }

    @Test
    void sumsEveryMatchingWorkOrderOnceAndKeepsTenantScope() {
        TenantContext.set("customer-b", "admin");
        when(workOrderMapper.selectList(any())).thenReturn(List.of(
            order("PI-1", "02PT1", "12.3456"),
            order("PI-1", "02PT1", "7.6544"),
            order("PI-1", "02PT2", "99")));

        var totals = new ScrapMaterialAreaService(workOrderMapper).totals(List.of(
            new ScrapMaterialAreaService.Key("PI-1", "02PT1"),
            new ScrapMaterialAreaService.Key("PI-2", "02PT2")));

        assertThat(totals).containsExactly(new ScrapMaterialAreaService.Total("PI-1", "02PT1", new BigDecimal("20.0000")));
        verify(workOrderMapper).selectList(org.mockito.ArgumentMatchers.argThat(wrapper ->
            wrapper instanceof QueryWrapper<?> query
                && query.getSqlSegment().contains("tenant_code")
                && query.getParamNameValuePairs().containsValue("customer-b")));
    }

    private WorkOrder order(String orderNo, String internalNo, String area) {
        WorkOrder order = new WorkOrder();
        order.setCustomerOrderNo(orderNo);
        order.setInternalProductNo(internalNo);
        order.setMaterialArea(new BigDecimal(area));
        return order;
    }
}
