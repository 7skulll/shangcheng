package com.shangcheng.mall.address.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import com.shangcheng.mall.address.api.AddressContact;
import com.shangcheng.mall.address.api.AddressQueryService;
import com.shangcheng.mall.address.domain.AddressException;
import com.shangcheng.mall.address.domain.UserAddressEntity;
import com.shangcheng.mall.address.mapper.UserAddressMapper;
import com.shangcheng.mall.address.web.AddressDtos;
import com.shangcheng.mall.user.domain.UserAuthException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AddressService implements AddressQueryService {

    private final UserAddressMapper addressMapper;
    private final Clock clock;

    public AddressService(UserAddressMapper addressMapper, Clock clock) {
        this.addressMapper = addressMapper;
        this.clock = clock;
    }

    @Transactional
    public AddressDtos.AddressResponse create(long userId, AddressDtos.SaveAddressRequest request) {
        lockAddressBook(userId);
        LocalDateTime now = now();
        boolean hasAddresses = addressMapper.countByUser(userId) > 0;
        boolean makeDefault = Boolean.TRUE.equals(request.isDefault()) || !hasAddresses;
        if (makeDefault && hasAddresses) {
            addressMapper.clearDefault(userId, now);
        }
        UserAddressEntity entity = new UserAddressEntity();
        entity.setUserId(userId);
        applyFields(entity, request);
        entity.setDefaultFlag(makeDefault ? 1 : 0);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        addressMapper.insert(entity);
        return toResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<AddressDtos.AddressResponse> list(long userId) {
        return addressMapper.findByUserId(userId).stream().map(AddressService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AddressDtos.AddressResponse get(long userId, long addressId) {
        return toResponse(requireOwned(userId, addressId));
    }

    @Transactional
    public AddressDtos.AddressResponse update(long userId, long addressId,
                                              AddressDtos.SaveAddressRequest request) {
        lockAddressBook(userId);
        UserAddressEntity entity = requireOwned(userId, addressId);
        LocalDateTime now = now();
        applyFields(entity, request);
        boolean wasDefault = entity.getDefaultFlag() != null && entity.getDefaultFlag() == 1;
        if (Boolean.TRUE.equals(request.isDefault())) {
            addressMapper.clearDefault(userId, now);
            entity.setDefaultFlag(1);
        } else if (Boolean.FALSE.equals(request.isDefault()) && wasDefault) {
            entity.setDefaultFlag(0);
        }
        entity.setUpdatedAt(now);
        addressMapper.updateById(entity);
        if (entity.getDefaultFlag() == 0) {
            promoteDefaultIfMissing(userId, now);
        }
        return toResponse(requireOwned(userId, addressId));
    }

    @Transactional
    public void delete(long userId, long addressId) {
        lockAddressBook(userId);
        UserAddressEntity entity = requireOwned(userId, addressId);
        LocalDateTime now = now();
        addressMapper.deleteById(addressId);
        if (entity.getDefaultFlag() != null && entity.getDefaultFlag() == 1) {
            promoteDefaultIfMissing(userId, now);
        }
    }

    @Transactional
    public AddressDtos.AddressResponse setDefault(long userId, long addressId) {
        lockAddressBook(userId);
        requireOwned(userId, addressId);
        LocalDateTime now = now();
        addressMapper.clearDefault(userId, now);
        addressMapper.markDefault(userId, addressId, now);
        return toResponse(requireOwned(userId, addressId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AddressContact> findOwnedAddress(long userId, long addressId) {
        UserAddressEntity entity = addressMapper.findOwned(userId, addressId);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(new AddressContact(
                entity.getId(),
                entity.getReceiverName(),
                entity.getReceiverPhone(),
                composeAddress(entity)));
    }

    private void lockAddressBook(long userId) {
        // Serialize writes for this user before reading any address, even when the book is empty.
        if (addressMapper.lockAddressBookOwner(userId) == null) {
            throw UserAuthException.unauthorized("Authentication required");
        }
    }

    private UserAddressEntity requireOwned(long userId, long addressId) {
        UserAddressEntity entity = addressMapper.findOwned(userId, addressId);
        if (entity == null) {
            throw AddressException.notFound(addressId);
        }
        return entity;
    }

    private void promoteDefaultIfMissing(long userId, LocalDateTime now) {
        if (addressMapper.countDefaultByUser(userId) > 0) {
            return;
        }
        UserAddressEntity candidate = addressMapper.findFirstByUserId(userId);
        if (candidate != null) {
            addressMapper.markDefault(userId, candidate.getId(), now);
        }
    }

    private static void applyFields(UserAddressEntity entity, AddressDtos.SaveAddressRequest request) {
        entity.setReceiverName(request.receiverName().trim());
        entity.setReceiverPhone(request.receiverPhone().trim());
        entity.setProvince(request.province().trim());
        entity.setCity(request.city().trim());
        entity.setDistrict(request.district().trim());
        entity.setDetail(request.detail().trim());
    }

    static String composeAddress(UserAddressEntity entity) {
        StringBuilder sb = new StringBuilder();
        append(sb, entity.getProvince());
        if (!entity.getCity().equals(entity.getProvince())) {
            append(sb, entity.getCity());
        }
        append(sb, entity.getDistrict());
        append(sb, entity.getDetail());
        return sb.toString();
    }

    private static void append(StringBuilder sb, String part) {
        if (part == null || part.isBlank()) {
            return;
        }
        if (!sb.isEmpty()) {
            sb.append(' ');
        }
        sb.append(part.trim());
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static AddressDtos.AddressResponse toResponse(UserAddressEntity entity) {
        return new AddressDtos.AddressResponse(
                entity.getId(),
                entity.getReceiverName(),
                entity.getReceiverPhone(),
                entity.getProvince(),
                entity.getCity(),
                entity.getDistrict(),
                entity.getDetail(),
                entity.getDefaultFlag() != null && entity.getDefaultFlag() == 1,
                toInstant(entity.getCreatedAt()),
                toInstant(entity.getUpdatedAt()));
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
