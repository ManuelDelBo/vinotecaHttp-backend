package com.utn.vinoteca.features.user.mapper;

import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.RoleEntity;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.user.dto.UserResponseDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Un usuario sin credenciales no debe romper el listado de usuarios. */
class UserMapperTest {

    private final UserMapper mapper = new UserMapper(new ModelMapper());

    private UserEntity user() {
        UserEntity user = new UserEntity();
        user.setEmail("ana@test.com");
        user.setName("Ana");
        user.setLastName("Lopez");
        return user;
    }

    @Test
    void userWithoutCredentials_isMappedWithoutRoles() {
        UserResponseDTO dto = mapper.toResponse(user(), null);

        assertThat(dto.getEmail()).isEqualTo("ana@test.com");
        assertThat(dto.getRoles()).isEmpty();
    }

    @Test
    void credentialsWithoutRoleSet_areMappedWithoutRoles() {
        CredentialsEntity credentials = new CredentialsEntity();
        credentials.setRoles(null);

        assertThat(mapper.toResponse(user(), credentials).getRoles()).isEmpty();
    }

    @Test
    void userWithCredentials_keepsItsRoles() {
        RoleEntity role = new RoleEntity();
        role.setRole(Roles.ROLE_EMPLOYEE);
        Set<RoleEntity> roles = new HashSet<>(Set.of(role));
        CredentialsEntity credentials = new CredentialsEntity();
        credentials.setRoles(roles);

        assertThat(mapper.toResponse(user(), credentials).getRoles()).containsExactly(Roles.ROLE_EMPLOYEE);
    }
}
