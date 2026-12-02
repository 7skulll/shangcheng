package com.shangcheng.mall.fulfillment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.shangcheng.mall.fulfillment.domain.FulfillmentException;
import com.shangcheng.mall.fulfillment.domain.ShipmentEntity;
import com.shangcheng.mall.fulfillment.mapper.ShipmentMapper;
import com.shangcheng.mall.fulfillment.port.FulfillmentTransition;
import com.shangcheng.mall.fulfillment.port.OrderFulfillmentPort;
import com.shangcheng.mall.fulfillment.web.FulfillmentDtos;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FulfillmentService {

    private static final String STATUS_SHIPPED = "SHIPPED";
    private static final String STATUS_COMPLETED = "COMPLETED";

    private final ShipmentMapper shipmentMapper;
    private final OrderFulfillmentPort fulfillmentPort;
    private final Clock clock;

    public FulfillmentService(ShipmentMapper shipmentMapper,
                              OrderFulfillmentPort fulfillmentPort,
                              Clock clock) {
        this.shipmentMapper = shipmentMapper;
        this.fulfillmentPort = fulfillmentPort;
        this.clock = clock;
    }

    /**
     * 管理员发货。发货记录写入与交易状态推进在同一个本地事务中，任一步失败整笔回滚。
     * 唯一键 {@code uk_shipment_order_no} 负责并发去重。
     */
    @Transactional
    public FulfillmentDtos.ShipmentResponse ship(long operatorId, String orderNo,
                                                 String carrier, String trackingNo) {
        String normalizedCarrier = requireText(carrier, "carrier");
        String normalizedTracking = requireText(trackingNo, "trackingNo");

        ShipmentEntity existing = shipmentMapper.findByOrderNo(orderNo);
        if (existing != null) {
            return repeatOrConflict(existing, normalizedCarrier, normalizedTracking);
        }

        LocalDateTime now = now();
        ShipmentEntity entity = new ShipmentEntity();
        entity.setOrderNo(orderNo);
        entity.setCarrier(normalizedCarrier);
        entity.setTrackingNo(normalizedTracking);
        entity.setShippedBy(operatorId);
        entity.setShippedAt(now);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            shipmentMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            ShipmentEntity raced = shipmentMapper.findByOrderNoForShare(orderNo);
            if (raced == null) {
                throw ex;
            }
            return repeatOrConflict(raced, normalizedCarrier, normalizedTracking);
        }

        FulfillmentTransition transition = fulfillmentPort.markShipped(orderNo);
        return toResponse(entity, transition.orderStatus(), toInstant(entity.getShippedAt()));
    }

    /**
     * 买家确认收货。归属与状态校验由交易服务完成，物流签收时间与状态推进同事务写入。
     */
    @Transactional
    public FulfillmentDtos.ShipmentResponse confirmReceived(long userId, String orderNo) {
        requireShipment(orderNo);
        FulfillmentTransition transition = fulfillmentPort.confirmReceived(userId, orderNo);
        shipmentMapper.markReceived(orderNo, now());
        ShipmentEntity current = requireShipment(orderNo);
        return toResponse(current, transition.orderStatus(), toInstant(current.getReceivedAt()));
    }

    /**
     * 物流查看。管理员可查看任意订单，买家只能查看本人订单。
     */
    @Transactional(readOnly = true)
    public FulfillmentDtos.ShipmentResponse getShipment(long viewerId, boolean admin, String orderNo) {
        ShipmentEntity shipment = requireShipment(orderNo);
        if (!admin) {
            long ownerId = fulfillmentPort.findOrderOwnerId(orderNo)
                    .orElseThrow(() -> FulfillmentException.notFound("ORDER_NOT_FOUND",
                            "Order not found: " + orderNo));
            if (ownerId != viewerId) {
                throw FulfillmentException.forbidden("SHIPMENT_FORBIDDEN",
                        "Access denied to shipment of order: " + orderNo);
            }
        }
        String status = shipment.getReceivedAt() == null ? STATUS_SHIPPED : STATUS_COMPLETED;
        return toResponse(shipment, status, toInstant(shipment.getReceivedAt()));
    }

    private FulfillmentDtos.ShipmentResponse repeatOrConflict(ShipmentEntity existing,
                                                              String carrier, String trackingNo) {
        if (existing.getCarrier().equalsIgnoreCase(carrier)
                && existing.getTrackingNo().equalsIgnoreCase(trackingNo)) {
            String status = existing.getReceivedAt() == null ? STATUS_SHIPPED : STATUS_COMPLETED;
            return toResponse(existing, status, toInstant(existing.getReceivedAt()));
        }
        throw FulfillmentException.conflict("SHIPMENT_CONFLICT",
                "Order " + existing.getOrderNo() + " was already shipped with carrier "
                        + existing.getCarrier() + " and tracking " + existing.getTrackingNo());
    }

    private ShipmentEntity requireShipment(String orderNo) {
        ShipmentEntity shipment = shipmentMapper.findByOrderNo(orderNo);
        if (shipment == null) {
            throw FulfillmentException.notFound("SHIPMENT_NOT_FOUND",
                    "Shipment not found for order: " + orderNo);
        }
        return shipment;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw FulfillmentException.badRequest("INVALID_SHIPMENT", field + " must not be blank");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 64) {
            throw FulfillmentException.badRequest("INVALID_SHIPMENT",
                    field + " must not exceed 64 characters");
        }
        return trimmed;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static FulfillmentDtos.ShipmentResponse toResponse(ShipmentEntity entity,
                                                               String orderStatus,
                                                               Instant receivedAt) {
        return new FulfillmentDtos.ShipmentResponse(
                entity.getOrderNo(),
                entity.getCarrier(),
                entity.getTrackingNo(),
                orderStatus,
                toInstant(entity.getShippedAt()),
                receivedAt);
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
