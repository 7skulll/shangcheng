package com.shangcheng.mall.order.port;

import java.util.Collection;
import java.util.Map;

public interface CatalogSkuReader {

    Map<Long, SkuCheckoutSnapshot> getSkuSnapshots(Collection<Long> skuIds);
}
