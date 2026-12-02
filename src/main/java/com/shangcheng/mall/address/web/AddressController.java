package com.shangcheng.mall.address.web;

import java.util.List;

import com.shangcheng.mall.address.service.AddressService;
import com.shangcheng.mall.user.api.AuthContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/addresses")
public class AddressController {

    private final AddressService addressService;
    private final AuthContext authContext;

    public AddressController(AddressService addressService, AuthContext authContext) {
        this.addressService = addressService;
        this.authContext = authContext;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AddressDtos.AddressResponse create(@Valid @RequestBody AddressDtos.SaveAddressRequest request) {
        long userId = authContext.requireCurrentUserId();
        return addressService.create(userId, request);
    }

    @GetMapping
    public List<AddressDtos.AddressResponse> list() {
        long userId = authContext.requireCurrentUserId();
        return addressService.list(userId);
    }

    @GetMapping("/{addressId}")
    public AddressDtos.AddressResponse get(@PathVariable long addressId) {
        long userId = authContext.requireCurrentUserId();
        return addressService.get(userId, addressId);
    }

    @PutMapping("/{addressId}")
    public AddressDtos.AddressResponse update(@PathVariable long addressId,
                                              @Valid @RequestBody AddressDtos.SaveAddressRequest request) {
        long userId = authContext.requireCurrentUserId();
        return addressService.update(userId, addressId, request);
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long addressId) {
        long userId = authContext.requireCurrentUserId();
        addressService.delete(userId, addressId);
    }

    @PostMapping("/{addressId}/default")
    public AddressDtos.AddressResponse setDefault(@PathVariable long addressId) {
        long userId = authContext.requireCurrentUserId();
        return addressService.setDefault(userId, addressId);
    }
}
