package com.pcbqms.reporting.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pcbqms.common.tenancy.TenantContext;
import com.pcbqms.workorder.domain.WorkOrder;
import com.pcbqms.workorder.infrastructure.persistence.WorkOrderMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class ScrapMaterialAreaService {
    private final WorkOrderMapper workOrderMapper;

    public record Key(String customerOrderNo, String internalProductNo) { }
    public record Total(String customerOrderNo, String internalProductNo, BigDecimal totalMaterialArea) { }

    public List<Total> totals(List<Key> keys) {
        if (keys == null || keys.isEmpty()) return List.of();
        if (keys.size() > 500) throw new IllegalArgumentException("每次最多查询 500 组订单编号和厂内编号");
        Set<Key> requested = new LinkedHashSet<>();
        for (Key key : keys) {
            if (key != null && StringUtils.hasText(key.customerOrderNo())
                && StringUtils.hasText(key.internalProductNo())) {
                requested.add(new Key(key.customerOrderNo().trim(), key.internalProductNo().trim()));
            }
        }
        if (requested.isEmpty()) return List.of();

        Set<String> orderNos = new LinkedHashSet<>();
        Set<String> internalNos = new LinkedHashSet<>();
        requested.forEach(key -> {
            orderNos.add(key.customerOrderNo());
            internalNos.add(key.internalProductNo());
        });
        List<WorkOrder> orders = workOrderMapper.selectList(Wrappers.query(WorkOrder.class)
            .select("customer_order_no", "internal_product_no", "material_area")
            .eq("tenant_code", TenantContext.tenantCode())
            .in("customer_order_no", orderNos)
            .in("internal_product_no", internalNos));
        Map<Key, BigDecimal> totals = new LinkedHashMap<>();
        for (WorkOrder order : orders) {
            if (order.getMaterialArea() == null || !StringUtils.hasText(order.getCustomerOrderNo())
                || !StringUtils.hasText(order.getInternalProductNo())) continue;
            Key key = new Key(order.getCustomerOrderNo().trim(), order.getInternalProductNo().trim());
            if (requested.contains(key)) totals.merge(key, order.getMaterialArea(), BigDecimal::add);
        }
        List<Total> result = new ArrayList<>();
        requested.forEach(key -> {
            BigDecimal area = totals.get(key);
            if (area != null) result.add(new Total(key.customerOrderNo(), key.internalProductNo(), area));
        });
        return result;
    }
}
