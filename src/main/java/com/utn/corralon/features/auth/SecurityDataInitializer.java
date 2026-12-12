package com.utn.corralon.features.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@RequiredArgsConstructor
public class SecurityDataInitializer {

    private static final Logger log = LoggerFactory.getLogger(SecurityDataInitializer.class);
    private final PermitRepository permitRepository;
    private final RolesRepository roleRepository;

    /**
     * Se ejecuta en cada arranque y REEMPLAZA los permisos de cada rol por los definidos aca: un cambio hecho a mano
     * en la base se pierde. Para cambiar lo que puede hacer un rol, se modifica este metodo (y {@link Permits}).
     * ADMIN recibe siempre todos los permisos existentes.
     */
    @Bean
    CommandLineRunner init() {

        return args -> {

            for (Permits permit : Permits.values()) {

                if (permitRepository.findByPermit(permit).isEmpty()) {

                    permitRepository.save(
                            PermitEntity.builder()
                                    .permit(permit)
                                    .build()
                    );
                }
            }

            RoleEntity admin = roleRepository.findByRole(Roles.ROLE_ADMIN)
                    .orElseGet(() -> new RoleEntity(Roles.ROLE_ADMIN));

            admin.getPermits().clear();
            admin.getPermits().addAll(
                    permitRepository.findAll()
            );

            roleRepository.save(admin);

            // GUEST
            createOrUpdateRole(
                    Roles.ROLE_GUEST,
                    List.of(
                            Permits.PRODUCT_READ,
                            Permits.PRODUCT_LIST,
                            Permits.PRODUCT_VARIANT_READ,
                            Permits.PRODUCT_VARIANT_LIST,
                            Permits.CATEGORY_READ,
                            Permits.CATEGORY_LIST,
                            Permits.BRAND_READ,
                            Permits.BRAND_LIST,
                            Permits.OFFER_READ,
                            Permits.OFFER_LIST
                    )
            );

            // CUSTOMER
            createOrUpdateRole(
                    Roles.ROLE_CUSTOMER,
                    List.of(
                            Permits.PRODUCT_READ,
                            Permits.PRODUCT_LIST,
                            Permits.PRODUCT_VARIANT_READ,
                            Permits.PRODUCT_VARIANT_LIST,
                            Permits.CATEGORY_READ,
                            Permits.CATEGORY_LIST,
                            Permits.BRAND_READ,
                            Permits.BRAND_LIST,
                            Permits.OFFER_READ,
                            Permits.OFFER_LIST,

                            Permits.ADDRESS_CREATE,
                            Permits.ADDRESS_READ,
                            Permits.ADDRESS_LIST_BY_USER,
                            Permits.ADDRESS_UPDATE,
                            Permits.ADDRESS_DELETE,

                            Permits.CART_CREATE_OR_UPDATE,
                            Permits.CART_READ,
                            Permits.CART_UPDATE_ITEM_QUANTITY,
                            Permits.CART_CLEAR,
                            Permits.CART_CHECKOUT,

                            Permits.ORDER_READ,
                            Permits.ORDER_READ_BY_USER,
                            Permits.ORDER_CANCEL_OWN,

                            Permits.PAYMENT_CREATE,
                            Permits.PAYMENT_READ,

                            Permits.NOTIFICATION_READ_BY_USER,
                            Permits.NOTIFICATION_MARK_AS_READ,
                            Permits.NOTIFICATION_MARK_ALL_AS_READ
                    )
            );

            // EMPLOYEE
            createOrUpdateRole(
                    Roles.ROLE_EMPLOYEE,
                    List.of(
                            Permits.PRODUCT_READ,
                            Permits.PRODUCT_LIST,
                            Permits.PRODUCT_LIST_INACTIVE,
                            Permits.PRODUCT_CREATE,
                            Permits.PRODUCT_UPDATE,
                            Permits.PRODUCT_DELETE,
                            Permits.PRODUCT_ACTIVATE,

                            Permits.PRODUCT_VARIANT_READ,
                            Permits.PRODUCT_VARIANT_LIST,
                            Permits.PRODUCT_VARIANT_LIST_INACTIVE,
                            Permits.PRODUCT_VARIANT_CREATE,
                            Permits.PRODUCT_VARIANT_UPDATE,
                            Permits.PRODUCT_VARIANT_DELETE,
                            Permits.PRODUCT_VARIANT_ACTIVATE,

                            Permits.STOCK_READ,
                            Permits.STOCK_ENTRY,
                            Permits.STOCK_ADJUSTMENT,
                            // Costos de compra para operar el inventario. PROFITABILITY_READ no: solo ADMIN
                            Permits.COST_READ,
                            // Estadisticas operativas (sin facturacion ni rentabilidad)
                            Permits.STATS_READ,

                            Permits.STOCK_MOVEMENT_READ,
                            Permits.STOCK_MOVEMENT_LIST_BY_VARIANT,

                            Permits.CATEGORY_READ,
                            Permits.CATEGORY_LIST,
                            Permits.CATEGORY_LIST_INACTIVE,
                            Permits.CATEGORY_CREATE,
                            Permits.CATEGORY_UPDATE,
                            Permits.CATEGORY_DELETE,
                            Permits.CATEGORY_ACTIVATE,

                            Permits.BRAND_READ,
                            Permits.BRAND_LIST,
                            Permits.BRAND_LIST_INACTIVE,
                            Permits.BRAND_CREATE,
                            Permits.BRAND_UPDATE,
                            Permits.BRAND_DELETE,
                            Permits.BRAND_ACTIVATE,

                            Permits.SUPPLIER_READ,
                            Permits.SUPPLIER_LIST,
                            Permits.SUPPLIER_LIST_INACTIVE,
                            Permits.SUPPLIER_CREATE,
                            Permits.SUPPLIER_UPDATE,
                            Permits.SUPPLIER_DELETE,
                            Permits.SUPPLIER_ACTIVATE,

                            Permits.OFFER_CREATE,
                            Permits.OFFER_ADD_PRODUCT,
                            Permits.OFFER_REMOVE_PRODUCT,
                            Permits.OFFER_ACTIVATE,
                            Permits.OFFER_DEACTIVATE,

                            // Campanas y promociones (el envio masivo de correo queda solo para ADMIN)
                            Permits.CAMPAIGN_CREATE,
                            Permits.CAMPAIGN_READ,
                            Permits.CAMPAIGN_LIST,
                            Permits.CAMPAIGN_UPDATE,
                            Permits.CAMPAIGN_ACTIVATE,
                            Permits.CAMPAIGN_DEACTIVATE,
                            Permits.PROMOTION_CREATE,
                            Permits.PROMOTION_READ,
                            Permits.PROMOTION_LIST,
                            Permits.PROMOTION_UPDATE,
                            Permits.PROMOTION_ACTIVATE,
                            Permits.PROMOTION_DEACTIVATE,
                            Permits.PROMOTION_MANAGE_SCOPE,

                            Permits.ORDER_READ_ALL,
                            Permits.ORDER_CANCEL_ANY,
                            Permits.ORDER_MANAGE_STATUS,
                            // Verificar y confirmar pagos (transferencias)
                            Permits.PAYMENT_READ,
                            Permits.PAYMENT_CONFIRM
                    )
            );

            log.info("Seguridad inicializada: {} permisos, {} roles",
                    permitRepository.count(), roleRepository.count());
        };
    }

    private void createOrUpdateRole(
            Roles role,
            List<Permits> permits
    ) {
        RoleEntity roleEntity = roleRepository.findByRole(role)
                .orElseGet(() -> new RoleEntity(role));

        roleEntity.getPermits().clear();

        permits.forEach(permission ->
                permitRepository.findByPermit(permission)
                        .ifPresent(roleEntity::addPermit)
        );

        roleRepository.save(roleEntity);
    }

}
