package com.shangcheng.mall.trade;

import java.util.List;

import com.shangcheng.mall.aftersale.web.DevAftersaleRefundController;
import com.shangcheng.mall.inventory.web.DevInventoryController;
import com.shangcheng.mall.order.port.CartCheckoutItem;
import com.shangcheng.mall.order.service.OrderRequestHasher;
import com.shangcheng.mall.payment.service.MockPaymentService;
import com.shangcheng.mall.payment.web.DevMockPaymentController;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class DevProfileGatingTest {

    @Test
    void devControllersAreRestrictedToDevAndTestProfiles() {
        Profile payProfile = DevMockPaymentController.class.getAnnotation(Profile.class);
        assertNotNull(payProfile);
        assertArrayEquals(new String[] {"dev", "test"}, payProfile.value());

        Profile invProfile = DevInventoryController.class.getAnnotation(Profile.class);
        assertNotNull(invProfile);
        assertArrayEquals(new String[] {"dev", "test"}, invProfile.value());

        Profile refundProfile = DevAftersaleRefundController.class.getAnnotation(Profile.class);
        assertNotNull(refundProfile);
        assertArrayEquals(new String[] {"dev", "test"}, refundProfile.value());
    }

    @Test
    void mockPaymentServiceIsNotWiredInRelease() {
        // 发布环境没有渠道也要先保证不存在绕过渠道的支付确认路径
        Profile profile = MockPaymentService.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertArrayEquals(new String[] {"dev", "test"}, profile.value());
    }

    @Test
    void requestHashIsCanonicalRegardlessOfItemOrder() {
        String hashA = OrderRequestHasher.hashItems(List.of(
                new CartCheckoutItem(200L, 1, 3L),
                new CartCheckoutItem(100L, 2, 1L)));
        String hashB = OrderRequestHasher.hashItems(List.of(
                new CartCheckoutItem(100L, 2, 1L),
                new CartCheckoutItem(200L, 1, 3L)));
        String hashDifferentQty = OrderRequestHasher.hashItems(List.of(
                new CartCheckoutItem(100L, 3, 1L),
                new CartCheckoutItem(200L, 1, 3L)));

        assertEquals(hashA, hashB);
        assertNotEquals(hashA, hashDifferentQty);
    }
}
