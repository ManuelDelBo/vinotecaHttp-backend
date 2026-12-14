package com.utn.vinoteca.features.address.mapper;

import com.utn.vinoteca.features.address.entity.AddressEntity;
import com.utn.vinoteca.features.address.dto.AddressResponseDTO;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;

@Component
public class AddressMapper {
    private final ModelMapper modelMapper;

    public AddressMapper(ModelMapper modelMapper) {
        this.modelMapper = modelMapper;
    }

    public AddressResponseDTO toResponse(AddressEntity address) {
        AddressResponseDTO dto =
         modelMapper.map(address, AddressResponseDTO.class);
        dto.setUserExternalId(address.getUser().getExternalId());
        // Explicitos: no dependen de como ModelMapper trate numeros y fechas.
        dto.setProvince(address.getProvince());
        dto.setCountryCode(address.getCountryCode());
        dto.setLatitude(address.getLatitude());
        dto.setLongitude(address.getLongitude());
        dto.setLocationConfirmedAt(address.getLocationConfirmedAt());
        return dto;
    }
}
