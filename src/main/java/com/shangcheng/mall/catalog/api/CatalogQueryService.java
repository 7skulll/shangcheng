package com.shangcheng.mall.catalog.api;

import java.util.Collection;
import java.util.Map;

public interface CatalogQueryService {

    Map<Long, CatalogSkuSnapshot> getSkuSnapshotsFromDb(Collection<Long> skuIds);
}
