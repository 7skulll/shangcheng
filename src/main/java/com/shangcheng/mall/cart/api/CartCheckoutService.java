package com.shangcheng.mall.cart.api;

import java.util.Collection;
import java.util.List;

public interface CartCheckoutService {

    List<CartItemSnapshot> listSelectedItems(long userId);

    int removeMatchingVersionItems(long userId, Collection<CartItemVersion> items);
}
