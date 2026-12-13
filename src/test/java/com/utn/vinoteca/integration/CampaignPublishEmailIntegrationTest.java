package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.campaign.repository.CampaignRepository;
import com.utn.vinoteca.features.notifications.dto.CampaignEmailContent;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa B: correo simple al publicar una campana. SIN correos reales: IEmailService es un mock (la base de los tests lo
 * reemplaza); se habilita el correo y el aviso masivo solo para que la logica llegue a «enviar» al mock.
 */
@TestPropertySource(properties = {
        "app.mail.enabled=true",
        "app.mail.from=tienda@test.com",
        "app.mail.promotions-enabled=true"
})
class CampaignPublishEmailIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private ApplicationContext context;

    private String admin;
    private ProductVariantEntity variant;

    @BeforeEach
    void setUp() throws Exception {
        reset(emailService);
        when(emailService.sendCampaignEmail(anyString(), any(), any())).thenReturn(true);
        admin = adminToken();
        variant = wine("1000.00");
    }

    // ------------------------------------------------------------------ utilidades

    /** Crea una campana con una promocion (lista para publicar). */
    private String campaign(String token, Boolean sendEmail, LocalDateTime start, LocalDateTime end, String description) throws Exception {
        String body = campaignJson("Camp " + shortId(), null, start, end, sendEmail);

        if (description != null) {
            body = body.replace("\"description\":\"Descripcion\"", "\"description\":\"" + description + "\"");
        }

        String id = idOf(postJson(token, "/api/campaigns", body).andExpect(status().isCreated()));
        createPromotion(admin, promotionJson("Promo", "PERCENT_OFF", "10", null, null, start, end, id, variantsJson(variant)));

        return id;
    }

    private String vigente(Boolean sendEmail) throws Exception {
        return campaign(admin, sendEmail, now().minusDays(1), now().plusDays(5), null);
    }

    private org.springframework.test.web.servlet.ResultActions publish(String token, String campaign) throws Exception {
        return postEmpty(token, "/api/campaigns/" + campaign + "/activate");
    }

    private long audience() {
        return userRepository.countMailAudience(Roles.ROLE_CUSTOMER);
    }

    private void neverSends() {
        verify(emailService, after(700).never()).sendCampaignEmail(anyString(), any(), any());
    }

    private boolean storedFlag(String campaign) {
        return campaignRepository.findByExternalId(UUID.fromString(campaign)).orElseThrow().isSendEmailOnPublish();
    }

    // ------------------------------------------------------------------ casilla

    @Test
    void theOptionIsUncheckedByDefault_whetherOrNotTheFieldIsSent() throws Exception {
        String withoutField = idOf(postJson(admin, "/api/campaigns", campaignJson("Sin campo", null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sendEmailOnPublish").value(false)));

        assertThat(storedFlag(withoutField)).isFalse();

        postJson(admin, "/api/campaigns", campaignJson("Con null", null, now().plusDays(1), now().plusDays(2), null))
                .andExpect(jsonPath("$.sendEmailOnPublish").value(false));
    }

    @Test
    void adminCanCheckTheOption_andItIsSavedWithTheCampaign() throws Exception {
        String id = idOf(postJson(admin, "/api/campaigns", campaignJson("Marcada", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sendEmailOnPublish").value(true)));

        assertThat(storedFlag(id)).isTrue();

        putJson(admin, "/api/campaigns/" + id, campaignJson("Marcada", null, now().plusDays(1), now().plusDays(2), false))
                .andExpect(jsonPath("$.sendEmailOnPublish").value(false));
        assertThat(storedFlag(id)).isFalse();
    }

    @Test
    void editingWithoutTheFieldKeepsTheOption() throws Exception {
        String id = idOf(postJson(admin, "/api/campaigns", campaignJson("Marcada", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isCreated()));

        putJson(admin, "/api/campaigns/" + id, campaignJson("Renombrada", null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renombrada"))
                .andExpect(jsonPath("$.sendEmailOnPublish").value(true));
    }

    // ------------------------------------------------------------------ publicar

    @Test
    void publishingWithoutTheOption_sendsNoEmail() throws Exception {
        registerCustomer();
        String id = vigente(false);

        publish(admin, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.emailOutcome").doesNotExist());

        neverSends();
    }

    @Test
    void publishingWithTheOptionWhileInForce_sendsOneSimpleEmailToEachVerifiedCustomer() throws Exception {
        String verified = "verificado-" + shortId() + "@test.com";
        registerCustomer(verified);
        registerPendingCustomer("pendiente-" + shortId() + "@test.com");
        String longDescription = ("Vinos de la bodega en promocion. ").repeat(20);
        String id = campaign(admin, true, now().minusDays(1), now().plusDays(5), longDescription);
        long recipients = audience();

        publish(admin, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.emailOutcome.code").value("STARTED"))
                .andExpect(jsonPath("$.emailOutcome.recipients").value(recipients));

        ArgumentCaptor<String> emails = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<CampaignEmailContent> content = ArgumentCaptor.forClass(CampaignEmailContent.class);
        verify(emailService, timeout(10_000).times((int) recipients)).sendCampaignEmail(emails.capture(), any(), content.capture());

        assertThat(emails.getAllValues()).contains(verified).noneMatch(email -> email.startsWith("pendiente-"));

        // Solo nombre, descripcion breve y enlace: nada mas
        CampaignEmailContent sent = content.getValue();
        assertThat(sent.slug()).isEqualTo(campaignRepository.findByExternalId(UUID.fromString(id)).orElseThrow().getSlug());
        assertThat(sent.shortDescription()).hasSizeLessThanOrEqualTo(301).endsWith("…");
        assertThat(CampaignEmailContent.class.getRecordComponents()).extracting(component -> component.getName())
                .containsExactly("name", "shortDescription", "slug");
    }

    @Test
    void theOptionIsUsedOnce_unpublishingAndPublishingAgainDoesNotRepeatTheEmail() throws Exception {
        registerCustomer();
        String id = vigente(true);
        int recipients = (int) audience();

        publish(admin, id).andExpect(jsonPath("$.emailOutcome.code").value("STARTED"));
        verify(emailService, timeout(10_000).times(recipients)).sendCampaignEmail(anyString(), any(), any());
        assertThat(storedFlag(id)).isFalse();

        postEmpty(admin, "/api/campaigns/" + id + "/deactivate").andExpect(status().isOk());
        publish(admin, id).andExpect(status().isOk()).andExpect(jsonPath("$.emailOutcome").doesNotExist());

        verify(emailService, after(700).times(recipients)).sendCampaignEmail(anyString(), any(), any());
    }

    @Test
    void publishingAnAlreadyPublishedCampaignAgainDoesNothing() throws Exception {
        registerCustomer();
        String id = vigente(false);
        publish(admin, id).andExpect(status().isOk());
        // Se marca la casilla con la campana ya publicada: publicar de nuevo algo ya publicado no envia
        putJson(admin, "/api/campaigns/" + id, campaignJson("Camp", null, now().minusDays(1), now().plusDays(5), true)).andExpect(status().isOk());

        publish(admin, id).andExpect(status().isOk()).andExpect(jsonPath("$.emailOutcome").doesNotExist());

        neverSends();
        assertThat(storedFlag(id)).isTrue();
    }

    // ------------------------------------------------------------------ campana que todavia no empezo

    @Test
    void aFutureCampaignIsPublishedButNoEmailIsSent_andTheAdminIsToldWhy() throws Exception {
        registerCustomer();
        String id = campaign(admin, true, now().plusDays(2), now().plusDays(9), null);

        publish(admin, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.emailOutcome.code").value("NOT_STARTED"))
                .andExpect(jsonPath("$.emailOutcome.message", containsString("aún no está vigente")))
                .andExpect(jsonPath("$.emailOutcome.message", containsString("No se enviará automáticamente")));

        neverSends();
        assertThat(storedFlag(id)).isTrue();
    }

    @Test
    void nothingIsSentAutomaticallyWhenTheStartDateArrives() throws Exception {
        registerCustomer();
        String id = campaign(admin, true, now().plusDays(2), now().plusDays(9), null);
        publish(admin, id).andExpect(jsonPath("$.emailOutcome.code").value("NOT_STARTED"));

        // «Llega» la fecha de inicio: se mueve el inicio al pasado directamente en la base
        transaction().executeWithoutResult(status -> {
            CampaignEntity entity = campaignRepository.findByExternalId(UUID.fromString(id)).orElseThrow();
            entity.setStartAt(now().minusMinutes(5));
            campaignRepository.save(entity);
        });

        neverSends();

        // Y no hay ninguna tarea programada que pertenezca al modulo de campanas
        ScheduledAnnotationBeanPostProcessor processor = context.getBean(ScheduledAnnotationBeanPostProcessor.class);
        List<String> campaignTasks = new ArrayList<>();
        for (ScheduledTask task : processor.getScheduledTasks()) {
            if (task.getTask().getRunnable() instanceof ScheduledMethodRunnable runnable
                    && runnable.getTarget().getClass().getName().contains(".campaign.")) {
                campaignTasks.add(runnable.getTarget().getClass().getName());
            }
        }
        assertThat(campaignTasks).isEmpty();
    }

    // ------------------------------------------------------------------ permisos (validados en el backend)

    @Test
    void anEmployeeCannotRequestTheEmail_whenCreatingOrEditing() throws Exception {
        String employee = employeeToken();

        postJson(employee, "/api/campaigns", campaignJson("Empleado", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isForbidden());

        // Sin la casilla, o desmarcada, el empleado crea y edita con normalidad
        String id = idOf(postJson(employee, "/api/campaigns", campaignJson("Empleado", null, now().plusDays(1), now().plusDays(2), false))
                .andExpect(status().isCreated()));
        putJson(employee, "/api/campaigns/" + id, campaignJson("Empleado 2", null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isOk());
        putJson(employee, "/api/campaigns/" + id, campaignJson("Empleado 2", null, now().plusDays(1), now().plusDays(2), false))
                .andExpect(status().isOk());

        putJson(employee, "/api/campaigns/" + id, campaignJson("Empleado 2", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isForbidden());
        assertThat(storedFlag(id)).isFalse();
    }

    @Test
    void anEmployeeCannotUncheckAnOptionAnAdminSet() throws Exception {
        String employee = employeeToken();
        String id = idOf(postJson(admin, "/api/campaigns", campaignJson("Del admin", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isCreated()));

        putJson(employee, "/api/campaigns/" + id, campaignJson("Del admin", null, now().plusDays(1), now().plusDays(2), false))
                .andExpect(status().isForbidden());
        // Editar sin tocar la casilla si se puede, y la conserva
        putJson(employee, "/api/campaigns/" + id, campaignJson("Del admin 2", null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sendEmailOnPublish").value(true));
    }

    @Test
    void anEmployeePublishingACampaignTheAdminMarked_publishesButSendsNothing() throws Exception {
        registerCustomer();
        String employee = employeeToken();
        String id = vigente(true);

        publish(employee, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.emailOutcome.code").value("NOT_ALLOWED"))
                .andExpect(jsonPath("$.emailOutcome.message", containsString("administrador")));

        neverSends();
        assertThat(storedFlag(id)).isTrue();
    }

    @Test
    void customersAndVisitorsCannotCreateOrPublish() throws Exception {
        String customer = registerCustomer();
        String id = vigente(false);

        postJson(customer, "/api/campaigns", campaignJson("Cliente", null, now().plusDays(1), now().plusDays(2), true))
                .andExpect(status().isForbidden());
        publish(customer, id).andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/campaigns/" + id + "/activate"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ fallos

    @Test
    void aFailingEmailNeverRevertsOrBlocksThePublication() throws Exception {
        registerCustomer();
        when(emailService.sendCampaignEmail(anyString(), any(), any())).thenReturn(false);
        String id = vigente(true);

        publish(admin, id).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));

        verify(emailService, timeout(10_000).atLeastOnce()).sendCampaignEmail(anyString(), any(), any());
        mockMvc.perform(get("/api/campaigns/" + id).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void anExceptionWhileSendingNeverRevertsThePublication() throws Exception {
        registerCustomer();
        when(emailService.sendCampaignEmail(anyString(), any(), any())).thenThrow(new IllegalStateException("SMTP caido"));
        String id = vigente(true);

        publish(admin, id).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));

        verify(emailService, timeout(10_000).atLeastOnce()).sendCampaignEmail(anyString(), any(), any());
        assertThat(campaignRepository.findByExternalId(UUID.fromString(id)).orElseThrow().isActive()).isTrue();
    }

    // ------------------------------------------------------------------ concurrencia

    @Test
    void severalSimultaneousPublications_sendTheEmailOnlyOnce() throws Exception {
        registerCustomer();
        String id = vigente(true);
        int recipients = (int) audience();

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<String> click = () -> {
                    go.await();
                    return publish(admin, id).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                };
                results.add(pool.submit(click));
            }
            go.countDown();

            long started = 0;
            for (Future<String> result : results) {
                if (result.get().contains("\"code\":\"STARTED\"")) {
                    started++;
                }
            }

            assertThat(started).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        verify(emailService, timeout(10_000).times(recipients)).sendCampaignEmail(anyString(), any(), any());
        verify(emailService, after(700).times(recipients)).sendCampaignEmail(anyString(), any(), any());
    }

    @Test
    void thereAreNoSendsWhenThePublicationFails() throws Exception {
        registerCustomer();
        // Sin promociones: la publicacion se rechaza y, con ella, cualquier correo
        String id = idOf(postJson(admin, "/api/campaigns", campaignJson("Sin promos", null, now().minusDays(1), now().plusDays(2), true))
                .andExpect(status().isCreated()));

        publish(admin, id).andExpect(status().isConflict());

        verify(emailService, never()).sendCampaignEmail(anyString(), any(), any());
        assertThat(storedFlag(id)).isTrue();
    }
}
