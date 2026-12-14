package com.utn.vinoteca.features.campaign.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.FileStorageException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.campaign.dto.CampaignRequestDTO;
import com.utn.vinoteca.features.campaign.dto.CampaignResponseDTO;
import com.utn.vinoteca.features.campaign.dto.PublishEmailOutcomeDTO;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.campaign.repository.CampaignRepository;
import com.utn.vinoteca.features.imageStorage.ImageOperation;
import com.utn.vinoteca.features.imageStorage.ImageStorageGateway;
import com.utn.vinoteca.features.imageStorage.model.ImageRef;
import com.utn.vinoteca.features.imageStorage.model.StoredImage;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import com.utn.vinoteca.features.productImage.service.ImageFileSupport;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import com.utn.vinoteca.features.promotion.repository.PromotionRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gestion administrativa de campanas.
 *
 * <ul>
 *   <li>El slug es unico y da la direccion de la pagina publica (minusculas, numeros y guiones).</li>
 *   <li>No se publica (activa) sin al menos una promocion asociada.</li>
 *   <li>Las promociones asociadas nunca exceden la vigencia de la campana: al cambiar las fechas se revisan todas.</li>
 *   <li>Publicar NO activa sus promociones. Solo envia un correo si la campana tiene marcado «enviar email al publicar»
 *       (ver {@link CampaignPublishMailer}): un error de correo nunca revierte la publicacion.</li>
 * </ul>
 */
@Service
public class CampaignService implements ICampaignService {

    static final String COVERS_FOLDER = "campaigns";
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final int SLUG_MAX = 120;

    private final CampaignRepository campaignRepository;
    private final PromotionRepository promotionRepository;
    private final CampaignMapper mapper;
    private final ImageFileSupport imageFiles;
    private final ImageStorageGateway imageStorage;
    private final CampaignPublishMailer publishMailer;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public CampaignService(CampaignRepository campaignRepository,
                           PromotionRepository promotionRepository,
                           CampaignMapper mapper,
                           ImageFileSupport imageFiles,
                           ImageStorageGateway imageStorage,
                           CampaignPublishMailer publishMailer,
                           PlatformTransactionManager transactionManager,
                           @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.campaignRepository = campaignRepository;
        this.promotionRepository = promotionRepository;
        this.mapper = mapper;
        this.imageFiles = imageFiles;
        this.imageStorage = imageStorage;
        this.publishMailer = publishMailer;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    @Transactional
    public CampaignResponseDTO create(CampaignRequestDTO dto) {
        LocalDateTime now = LocalDateTime.now(clock);
        validateWindow(dto.startAt(), dto.endAt());
        requireFutureEnd(dto.endAt(), now);

        CampaignEntity campaign = CampaignEntity.builder().active(false).build();
        applyFields(campaign, dto);
        applySendEmailOnPublish(campaign, dto.sendEmailOnPublish());
        campaign.setSlug(resolveSlug(dto.slug(), campaign.getName(), null));

        return mapper.toResponse(campaignRepository.save(campaign));
    }

    @Override
    @Transactional
    public CampaignResponseDTO update(UUID externalId, CampaignRequestDTO dto) {
        CampaignEntity campaign = find(externalId);
        LocalDateTime now = LocalDateTime.now(clock);

        validateWindow(dto.startAt(), dto.endAt());

        boolean sameWindow = dto.startAt().equals(campaign.getStartAt()) && dto.endAt().equals(campaign.getEndAt());
        if (!sameWindow) {
            requireFutureEnd(dto.endAt(), now);
            assertPromotionsFit(campaign, dto);
        }

        applyFields(campaign, dto);
        applySendEmailOnPublish(campaign, dto.sendEmailOnPublish());
        // Sin slug en el pedido se conserva el actual: renombrar la campana no rompe los enlaces ya compartidos.
        if (dto.slug() != null && !dto.slug().isBlank() && !dto.slug().trim().equals(campaign.getSlug())) {
            campaign.setSlug(resolveSlug(dto.slug(), campaign.getName(), campaign.getId()));
        }

        return mapper.toResponse(campaignRepository.save(campaign));
    }

    @Override
    @Transactional(readOnly = true)
    public CampaignResponseDTO getByExternalId(UUID externalId) {
        return mapper.toResponse(find(externalId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CampaignResponseDTO> list(Boolean active, Pageable pageable) {
        return campaignRepository.search(active, pageable).map(mapper::toResponse);
    }

    /**
     * Publica la campana. La publicacion se confirma primero (en su propia transaccion) y recien despues, si
     * corresponde, se lanza el correo: un error de correo nunca la revierte ni la bloquea.
     */
    @Override
    public CampaignResponseDTO activate(UUID externalId) {
        boolean canSend = CampaignPublishMailer.currentUserCanSendEmail();

        Publication publication = transaction.execute(status -> publish(externalId, canSend));

        PublishEmailOutcomeDTO outcome = publication.notSent();

        if (publication.plan() != null) {
            outcome = publishMailer.launch(publication.plan());
        }

        return mapper.toResponse(publication.campaign(), outcome);
    }

    /** Resultado de publicar dentro de la transaccion: la campana, y el correo (a enviar o el motivo por el que no). */
    private record Publication(CampaignEntity campaign, CampaignPublishMailer.Plan plan, PublishEmailOutcomeDTO notSent) {
    }

    private Publication publish(UUID externalId, boolean canSend) {
        // La fila se bloquea: dos pedidos simultaneos de publicar no pueden enviar el correo dos veces.
        CampaignEntity campaign = campaignRepository.findByExternalIdForUpdate(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found. ID: ", externalId));
        LocalDateTime now = LocalDateTime.now(clock);

        if (promotionRepository.countByCampaignId(campaign.getId()) == 0) {
            throw new BusinessRuleException("No se puede publicar una campaña sin promociones: asociale al menos una.");
        }
        if (!campaign.getEndAt().isAfter(now)) {
            throw new BusinessRuleException("La campaña ya venció: cambiá sus fechas antes de publicarla.");
        }

        // El correo solo se considera al publicar de verdad (de no publicada a publicada): publicar algo ya publicado no hace nada.
        boolean publishing = !campaign.isActive();

        campaign.setActive(true);

        if (!publishing || !campaign.isSendEmailOnPublish()) {
            return new Publication(campaignRepository.save(campaign), null, null);
        }

        CampaignPublishMailer.Plan plan = publishMailer.plan(campaign, canSend, now);

        if (!plan.startable()) {
            // La casilla queda marcada: si el motivo se resuelve (por ejemplo, empieza la campana), se puede volver a publicar.
            return new Publication(campaignRepository.save(campaign), null, plan.notSent());
        }

        // Se usa una sola vez: despublicar y volver a publicar no repite el correo.
        campaign.setSendEmailOnPublish(false);

        return new Publication(campaignRepository.save(campaign), plan, null);
    }

    @Override
    @Transactional
    public CampaignResponseDTO deactivate(UUID externalId) {
        CampaignEntity campaign = find(externalId);
        campaign.setActive(false);

        return mapper.toResponse(campaignRepository.save(campaign));
    }

    /**
     * Sin transaccion alrededor: primero se sube y despues, con la fila de la campana BLOQUEADA, se reemplaza. Dos
     * reemplazos simultaneos se ordenan: el segundo ve la portada del primero como anterior y la registra para borrar.
     */
    @Override
    public CampaignResponseDTO uploadCover(UUID externalId, MultipartFile file) {
        // Sin cargar la entidad: una copia leida antes del bloqueo podria quedar desactualizada.
        if (!campaignRepository.existsByExternalId(externalId)) {
            throw new ResourceNotFoundException("Campaign not found. ID: ", externalId);
        }

        ValidatedImage validated = imageFiles.validate(file);
        ImageOperation operation = imageStorage.begin();
        CampaignResponseDTO response;

        try {
            StoredImage stored = operation.store(validated, COVERS_FOLDER);
            response = transaction.execute(status -> replaceCover(externalId, stored, operation));
        } catch (RuntimeException ex) {
            operation.abort();
            throw ex;
        }

        operation.afterCommit();
        return response;
    }

    @Override
    public CampaignResponseDTO removeCover(UUID externalId) {
        ImageOperation operation = imageStorage.begin();
        CampaignResponseDTO response = transaction.execute(status -> replaceCover(externalId, null, operation));

        operation.afterCommit();
        return response;
    }

    /** Dentro de la transaccion. {@code stored} nulo = quitar la portada. */
    private CampaignResponseDTO replaceCover(UUID externalId, StoredImage stored, ImageOperation operation) {
        CampaignEntity campaign = campaignRepository.findByExternalIdForUpdate(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found. ID: ", externalId));
        ImageRef previous = ImageRef.ofNullable(campaign.getCoverPublicId());

        campaign.setCoverImagePath(stored == null ? null : stored.imagePath());
        campaign.setCoverPublicId(stored == null ? null : stored.publicId());
        campaign.setCoverSecureUrl(stored == null ? null : stored.secureUrl());

        CampaignResponseDTO response = mapper.toResponse(campaignRepository.saveAndFlush(campaign));

        operation.confirmUploads();
        operation.deleteOnCommit(previous);
        return response;
    }

    // ------------------------------------------------------------------ reglas

    private void applyFields(CampaignEntity campaign, CampaignRequestDTO dto) {
        String name = dto.name() == null ? "" : dto.name().trim();
        if (name.isEmpty() || name.length() > 255) {
            throw new BadRequestException("El nombre es obligatorio y admite hasta 255 caracteres.");
        }

        String description = dto.description() == null ? null : dto.description().trim();
        if (description != null && description.length() > 2000) {
            throw new BadRequestException("La descripción admite hasta 2000 caracteres.");
        }

        campaign.setName(name);
        campaign.setDescription(description == null || description.isEmpty() ? null : description);
        campaign.setStartAt(dto.startAt());
        campaign.setEndAt(dto.endAt());
    }

    /**
     * Aplica «enviar email al publicar». Solo quien tiene CAMPAIGN_SEND_EMAIL (ADMIN) puede pedirlo o cambiarlo; lo
     * decide el backend con los permisos de la sesion, no el cliente. Nulo = no cambiar (en el alta, desmarcada).
     */
    private void applySendEmailOnPublish(CampaignEntity campaign, Boolean requested) {
        if (requested == null || requested == campaign.isSendEmailOnPublish()) {
            return;
        }

        if (!CampaignPublishMailer.currentUserCanSendEmail()) {
            throw new AccessDeniedException("Solo un administrador puede pedir el envío de correo de una campaña.");
        }

        campaign.setSendEmailOnPublish(requested);
    }

    private static void validateWindow(LocalDateTime startAt, LocalDateTime endAt) {
        if (startAt == null || endAt == null || !startAt.isBefore(endAt)) {
            throw new BadRequestException("La fecha de fin debe ser posterior a la de inicio.");
        }
    }

    private static void requireFutureEnd(LocalDateTime endAt, LocalDateTime now) {
        if (!endAt.isAfter(now)) {
            throw new BadRequestException("La vigencia ya terminó: la fecha de fin debe ser futura.");
        }
    }

    /** Las promociones de la campana no pueden quedar fuera de la nueva vigencia. */
    private void assertPromotionsFit(CampaignEntity campaign, CampaignRequestDTO dto) {
        if (campaign.getId() == null) {
            return;
        }

        List<PromotionEntity> outside = promotionRepository.findOutsideWindow(campaign.getId(), dto.startAt(), dto.endAt());

        if (!outside.isEmpty()) {
            throw new BusinessRuleException("Las promociones " + outside.stream().map(PromotionEntity::getName).toList()
                    + " quedarían fuera de la vigencia de la campaña: ajustalas primero.");
        }
    }

    /** Slug explicito (se valida) o generado desde el nombre (se desambigua con -2, -3...). */
    private String resolveSlug(String requested, String name, Long ownId) {
        if (requested != null && !requested.isBlank()) {
            String slug = requested.trim();

            if (slug.length() > SLUG_MAX || !SLUG.matcher(slug).matches()) {
                throw new BadRequestException(
                        "El slug admite minúsculas, números y guiones (sin espacios ni guiones al inicio o al final).");
            }
            if (exists(slug, ownId)) {
                throw new BusinessRuleException("Ya existe una campaña con el slug «" + slug + "».");
            }
            return slug;
        }

        String base = slugify(name);
        if (base.isEmpty()) {
            throw new BadRequestException("No se pudo generar el slug desde el nombre: indicá uno.");
        }

        String candidate = base;
        for (int suffix = 2; exists(candidate, ownId); suffix++) {
            String tail = "-" + suffix;
            candidate = base.substring(0, Math.min(base.length(), SLUG_MAX - tail.length())) + tail;
        }
        return candidate;
    }

    private boolean exists(String slug, Long ownId) {
        return ownId == null
                ? campaignRepository.existsBySlug(slug)
                : campaignRepository.existsBySlugAndIdNot(slug, ownId);
    }

    static String slugify(String text) {
        String normalized = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");

        return normalized.length() > SLUG_MAX
                ? normalized.substring(0, SLUG_MAX).replaceAll("-+$", "")
                : normalized;
    }

    private CampaignEntity find(UUID externalId) {
        return campaignRepository.findByExternalId(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found. ID: ", externalId));
    }
}
