package com.shangcheng.mall.order.port;

import java.util.List;

public interface CartCheckoutPort {

    List<CartCheckoutItem> getSelectedItems(long userId);

    void clearCheckedOutItems(long userId, List<CartItemVersion> items);
}
