package com.shangcheng.mall.address.web;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AddressDtos {

    private AddressDtos() {
    }

    public record SaveAddressRequest(
            @NotBlank @Size(max = 64) String receiverName,
            @NotBlank @Size(max = 32) String receiverPhone,
            @NotBlank @Size(max = 64) String province,
            @NotBlank @Size(max = 64) String city,
            @NotBlank @Size(max = 64) String district,
            @NotBlank @Size(max = 255) String detail,
            Boolean isDefault) {
    }

    public record AddressResponse(
            long addressId,
            String receiverName,
            String receiverPhone,
            String province,
            String city,
            String district,
            String detail,
            boolean isDefault,
            Instant createdAt,
            Instant updatedAt) {
    }
}
