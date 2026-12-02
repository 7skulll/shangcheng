package com.shangcheng.mall.fulfillment.web;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class FulfillmentDtos {

    private FulfillmentDtos() {
    }

    public record ShipOrderRequest(
            @NotBlank @Size(max = 64) String carrier,
            @NotBlank @Size(max = 64) String trackingNo) {
    }

    public record ShipmentResponse(
            String orderNo,
            String carrier,
            String trackingNo,
            String orderStatus,
            Instant shippedAt,
            Instant receivedAt) {
    }
}
