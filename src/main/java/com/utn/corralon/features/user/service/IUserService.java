package com.utn.corralon.features.user.service;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.auth.RegisterRequestDTO;
import com.utn.corralon.features.user.dto.UserProfileUpdateDTO;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.dto.UserUpdateDTO;
import com.utn.corralon.features.user.dto.UserResponseDTO;

import java.util.List;
import java.util.UUID;

public interface IUserService {
    UserResponseDTO create(UserRequestDTO dto);
    UserResponseDTO register(RegisterRequestDTO dto);
    Page<UserResponseDTO> getAll(Roles role, Pageable pageable);
    UserResponseDTO getByExternalId(UUID externalId);
    UserResponseDTO getByEmail(String email);
    /**
     * Edicion de un usuario por un administrador.
     *
     * @param actorUsername usuario autenticado que edita: nadie puede cambiar
     *                      su propio rol
     */
    UserResponseDTO update(UUID externalId, UserUpdateDTO dto, String actorUsername);
    UserResponseDTO updateProfile(String email, UserProfileUpdateDTO dto);
    /**
     * Deshabilita un usuario.
     *
     * @param actorUsername usuario autenticado que pide la baja: nadie puede
     *                      deshabilitar su propia cuenta
     */
    void delete(UUID externalId, String actorUsername);
    Page<UserResponseDTO> getInactiveUsers(Roles role, Pageable pageable);
    void activate(UUID externalId);
}