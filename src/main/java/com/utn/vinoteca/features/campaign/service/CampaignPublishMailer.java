package com.utn.vinoteca.features.campaign.service;

import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.campaign.dto.PublishEmailOutcomeDTO;
import com.utn.vinoteca.features.campaign.dto.PublishEmailOutcomeDTO.Code;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.notifications.config.MailProperties;
import com.utn.vinoteca.features.notifications.dto.CampaignEmailContent;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Correo simple «al publicar» una campana. Es lo unico que hay del correo de campanas: sin envio manual, reenvio,
 * programacion, historial ni seguimiento.
 *
 * <ul>
 *   <li>{@link #plan}: decide, DENTRO de la transaccion de publicar, si hay que enviar y por que no (permiso, vigencia,
 *       correo desactivado, sin destinatarios). No envia nada.</li>
 *   <li>{@link #launch}: DESPUES de confirmar la publicacion, lanza el envio en un hilo aparte. Cualquier error se
 *       registra en el log y nunca llega a la publicacion.</li>
 * </ul>
 *
 * El contenido es solo el nombre de la campana, una descripcion breve y el enlace a su pagina publica.
 */
@Slf4j
@Component
public class CampaignPublishMailer {

    /** Permiso que habilita pedir y disparar el correo de una campana (lo tiene ADMIN, no EMPLOYEE). */
    public static final String SEND_EMAIL_PERMIT = "CAMPAIGN_SEND_EMAIL";

    static final int DESCRIPTION_MAX = 300;
    private static final int PAGE_SIZE = 200;

    /** Resultado de {@link #plan}: o un motivo por el que no se envia, o lo necesario para enviar. */
    public record Plan(PublishEmailOutcomeDTO notSent, CampaignEmailContent content, int recipients) {

        public boolean startable() {
            return notSent == null;
        }
    }

    private final UserRepository userRepository;
    private final IEmailService emailService;
    private final MailProperties mailProperties;
    private final TaskExecutor executor;

    public CampaignPublishMailer(UserRepository userRepository,
                                 IEmailService emailService,
                                 MailProperties mailProperties,
                                 @Qualifier("campaignEmailExecutor") TaskExecutor executor) {
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.mailProperties = mailProperties;
        this.executor = executor;
    }

    /**
     * ¿Quien hace el pedido puede enviar correos de campanas? Se lee de la sesion que valido el backend (el token),
     * nunca de lo que mande el cliente.
     */
    public static boolean currentUserCanSendEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }

        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (SEND_EMAIL_PERMIT.equals(authority.getAuthority())) {
                return true;
            }
        }

        return false;
    }

    public Plan plan(CampaignEntity campaign, boolean canSend, LocalDateTime now) {
        if (!canSend) {
            return skipped(Code.NOT_ALLOWED,
                    "La campaña se publicó, pero el correo no se envió: solo un administrador puede enviar correos de campañas.");
        }

        // Solo se envia si la campana ya esta vigente (inicio inclusivo, fin exclusivo): el enlace tiene que abrir.
        if (now.isBefore(campaign.getStartAt()) || !now.isBefore(campaign.getEndAt())) {
            return skipped(Code.NOT_STARTED,
                    "La campaña se publicó, pero el correo no se envió porque la campaña aún no está vigente. "
                            + "No se enviará automáticamente cuando empiece.");
        }

        if (!mailProperties.enabled()) {
            return skipped(Code.MAIL_DISABLED,
                    "La campaña se publicó, pero el correo no se envió: el correo está desactivado en este entorno.");
        }

        if (!mailProperties.promotionsEnabled()) {
            return skipped(Code.PROMOTIONS_DISABLED,
                    "La campaña se publicó, pero el correo no se envió: el envío de promociones está bloqueado en este entorno.");
        }

        long recipients = userRepository.countMailAudience(Roles.ROLE_CUSTOMER);

        if (recipients == 0) {
            return skipped(Code.NO_RECIPIENTS,
                    "La campaña se publicó, pero el correo no se envió: no hay clientes activos con el correo verificado.");
        }

        return new Plan(null,
                new CampaignEmailContent(campaign.getName(), shortDescription(campaign.getDescription()), campaign.getSlug()),
                (int) recipients);
    }

    /** Lanza el envio en segundo plano. Nunca lanza excepciones: un fallo se registra y se informa como COULD_NOT_START. */
    public PublishEmailOutcomeDTO launch(Plan plan) {
        try {
            executor.execute(() -> send(plan.content()));

            return new PublishEmailOutcomeDTO(Code.STARTED,
                    "La campaña se publicó y se está enviando el correo a " + plan.recipients()
                            + (plan.recipients() == 1 ? " cliente." : " clientes."),
                    plan.recipients());
        } catch (RuntimeException ex) {
            log.error("Correo de la campana '{}': no se pudo iniciar el envio ({})", plan.content().name(),
                    ex.getClass().getSimpleName());

            return skipped(Code.COULD_NOT_START,
                    "La campaña se publicó, pero no se pudo iniciar el envío del correo. Probá de nuevo más tarde.").notSent();
        }
    }

    /** Un destinatario a la vez; cada error se registra y no frena a los demas. */
    private void send(CampaignEmailContent content) {
        int sent = 0;
        int failed = 0;

        try {
            long after = 0L;
            boolean more = true;

            while (more) {
                List<UserRepository.MailRecipient> batch = userRepository.findMailAudience(
                        Roles.ROLE_CUSTOMER, after, PageRequest.of(0, PAGE_SIZE));

                for (UserRepository.MailRecipient recipient : batch) {
                    boolean delivered = false;

                    try {
                        delivered = emailService.sendCampaignEmail(recipient.getEmail(), recipient.getName(), content);
                    } catch (RuntimeException ex) {
                        log.error("Correo de la campana '{}': fallo inesperado ({})", content.name(), ex.getClass().getSimpleName());
                    }

                    if (delivered) {
                        sent++;
                    } else {
                        failed++;
                    }

                    after = recipient.getId();
                }

                more = batch.size() == PAGE_SIZE;
            }
        } catch (RuntimeException ex) {
            log.error("Correo de la campana '{}': el envio se interrumpio tras {} enviados ({})", content.name(), sent,
                    ex.getClass().getSimpleName());
            return;
        }

        if (sent == 0) {
            log.error("Correo de la campana '{}': no se entrego ningun correo ({} fallidos)", content.name(), failed);
        } else if (failed > 0) {
            log.warn("Correo de la campana '{}': {} enviados y {} fallidos", content.name(), sent, failed);
        } else {
            log.info("Correo de la campana '{}': {} enviados", content.name(), sent);
        }
    }

    /** Descripcion breve: sin saltos de linea y de hasta unos 300 caracteres, cortada en una palabra y con «…». */
    static String shortDescription(String description) {
        if (description == null) {
            return "";
        }

        String text = description.trim().replaceAll("\\s+", " ");

        if (text.length() <= DESCRIPTION_MAX) {
            return text;
        }

        String cut = text.substring(0, DESCRIPTION_MAX);
        int lastSpace = cut.lastIndexOf(' ');

        // Si no hay un espacio razonable, se corta a la fuerza (una "palabra" larguisima).
        return (lastSpace >= DESCRIPTION_MAX * 2 / 3 ? cut.substring(0, lastSpace) : cut).replaceAll("[\\s.,;:]+$", "") + "…";
    }

    private static Plan skipped(Code code, String message) {
        return new Plan(PublishEmailOutcomeDTO.of(code, message), null, 0);
    }
}
