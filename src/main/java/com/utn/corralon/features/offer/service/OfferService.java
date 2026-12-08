package com.utn.corralon.features.offer.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.notifications.service.IEmailService;
import com.utn.corralon.features.offer.dto.OfferRequestDTO;
import com.utn.corralon.features.offer.dto.OfferResponseDTO;
import com.utn.corralon.features.offer.entity.OfferEntity;
import com.utn.corralon.features.offer.mapper.OfferMapper;
import com.utn.corralon.features.offer.repository.OfferRepository;
import com.utn.corralon.features.offer_product.dto.OfferProductRequestDTO;
import com.utn.corralon.features.offer_product.entity.OfferProductEntity;
import com.utn.corralon.features.offer_product.mapper.OfferProductMapper;
import com.utn.corralon.features.offer_product.repository.OfferProductRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OfferService implements IOfferService {

    private final OfferRepository offerRepository;
    private final OfferProductRepository offerProductRepository;
    private final ProductVariantRepository productVariantRepository;
    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final IEmailService emailService;

    private final OfferMapper offerMapper;
    private final OfferProductMapper offerProductMapper;

    // Crear una nueva oferta con fechas y porcentaje de descuento válidos
    @Override
    @Transactional
    public OfferResponseDTO create(OfferRequestDTO dto) {
        if (dto.getEndDate().isBefore(dto.getStartDate())) {
            throw new BusinessRuleException("End date must be after start date");
        }
        if (dto.getDiscountPercentage().compareTo(BigDecimal.ZERO) <= 0
                || dto.getDiscountPercentage().compareTo(new BigDecimal("100")) > 0) {
            throw new BusinessRuleException("Discount percentage must be between 0 and 100");
        }

        OfferEntity entity = offerMapper.toEntity(dto);
        entity.setCreatedAt(AppTime.now());
        entity.setActive(true);

        OfferEntity saved = offerRepository.save(entity);
        return offerMapper.toResponse(saved);
    }

    // Agregar un producto a una oferta activa, validando que no esté repetido y que el precio con descuento sea menor al original
    @Override
    @Transactional
    public OfferResponseDTO addProductToOffer(OfferProductRequestDTO dto) {
        OfferEntity offer = offerRepository.findByExternalIdAndActiveTrue(dto.getOfferId())
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found with ID: ", dto.getOfferId()));

        ProductVariantEntity variant = productVariantRepository.findByExternalIdAndActiveTrue(dto.getProductVariantId())
                .orElseThrow(() -> new ResourceNotFoundException("Product variant not found with ID: ", dto.getProductVariantId()));

        if (offerProductRepository.existsByOfferExternalIdAndProductVariantExternalId(
                dto.getOfferId(), dto.getProductVariantId())) {
            throw new BusinessRuleException("Product variant is already associated with this offer");
        }

        if (dto.getDiscountedPrice().compareTo(variant.getPrice()) >= 0) {
            throw new BusinessRuleException("Discounted price must be less than the regular price");
        }

        OfferProductEntity offerProduct = offerProductMapper.toEntity(dto, offer, variant);
        offerProductRepository.save(offerProduct);

        return offerMapper.toResponse(offer);
    }

    // Sacar un producto de una oferta activa
    @Override
    @Transactional
    public OfferResponseDTO removeProductFromOffer(UUID offerExternalId, UUID productVariantExternalId) {
        OfferEntity offer = offerRepository.findByExternalIdAndActiveTrue(offerExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found with ID: ", offerExternalId));

        OfferProductEntity offerProduct = offerProductRepository
                .findByOfferExternalIdAndProductVariantExternalId(offerExternalId, productVariantExternalId)
                .orElseThrow(() -> new BusinessRuleException("Product variant is not associated with this offer"));

        offer.getOfferProducts().remove(offerProduct);
        offerRepository.save(offer);

        return offerMapper.toResponse(offer);
    }

    // Buscar una oferta por su ID, activa o inactiva
    @Override
    public OfferResponseDTO getByExternalId(UUID externalId) {
        OfferEntity offer = offerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found with ID: ", externalId));
        return offerMapper.toResponse(offer);
    }

    // Listar todas las ofertas activas
    @Override
    public List<OfferResponseDTO> getAllActive() {
        return offerRepository.findAllByActiveTrue().stream()
                .map(offerMapper::toResponse)
                .toList();
    }

    // Listar todas las ofertas inactivas
    @Override
    public List<OfferResponseDTO> getAllInactive() {
        return offerRepository.findAllByActiveFalse().stream()
                .map(offerMapper::toResponse)
                .toList();
    }

    // Activar una oferta que esté inactiva y que no haya vencido
    @Override
    @Transactional
    public void activate(UUID externalId) {
        OfferEntity offer = offerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found with ID: ", externalId));

        if (offer.getActive()) {
            throw new BusinessRuleException("Offer is already active");
        }

        if (offer.getEndDate().isBefore(AppTime.now())) {
            throw new BusinessRuleException("Cannot activate an offer whose end date has already passed");
        }

        offer.setActive(true);
        offerRepository.save(offer);

        OfferResponseDTO offerDTO = offerMapper.toResponse(offer);

        List<UserEntity> customers = userRepository.findAllByActiveTrue().stream()
                .filter(u -> credentialsRepository.findByUsername(u.getEmail())
                        .map(CredentialsEntity -> CredentialsEntity.getRoles().stream()
                                .anyMatch(r -> r.getRole() == Roles.ROLE_CUSTOMER))
                        .orElse(false))
                .toList();
        for (UserEntity customer : customers) {
            emailService.sendNewPromotionEmail(customer.getEmail(), customer.getName(), offerDTO);
        }
    }

    // Desactivar una oferta que esté activa
    @Override
    @Transactional
    public void deactivate(UUID externalId) {
        OfferEntity offer = offerRepository.findByExternalIdAndActiveTrue(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found with ID: ", externalId));

        if (!offer.getActive()) {
            throw new BusinessRuleException("Offer is already inactive");
        }

        offer.setActive(false);
        offerRepository.save(offer);
    }
}
