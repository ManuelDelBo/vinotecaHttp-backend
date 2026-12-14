package com.utn.vinoteca.features.campaign.service;

import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.campaign.dto.PublishEmailOutcomeDTO.Code;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.notifications.config.MailProperties;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Reglas del correo al publicar, sin base de datos ni correo real: todo son dobles. */
class CampaignPublishMailerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 10, 12, 0);

    private final UserRepository users = mock(UserRepository.class);
    private final IEmailService email = mock(IEmailService.class);
    private final TaskExecutor executor = mock(TaskExecutor.class);

    private MailProperties properties;
    private CampaignPublishMailer mailer;

    private static MailProperties properties(boolean enabled, boolean promotions) {
        MailProperties properties = mock(MailProperties.class);
        when(properties.enabled()).thenReturn(enabled);
        when(properties.promotionsEnabled()).thenReturn(promotions);
        return properties;
    }

    private static CampaignEntity campaign(LocalDateTime start, LocalDateTime end) {
        return CampaignEntity.builder().name("Vendimia").slug("vendimia").description("Los mejores vinos")
                .startAt(start).endAt(end).build();
    }

    @BeforeEach
    void setUp() {
        properties = properties(true, true);
        mailer = new CampaignPublishMailer(users, email, properties, executor);
        when(users.countMailAudience(Roles.ROLE_CUSTOMER)).thenReturn(3L);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aCampaignInForceIsPlannedForSending_withOnlyNameDescriptionAndLink() {
        CampaignPublishMailer.Plan plan = mailer.plan(campaign(NOW.minusDays(1), NOW.plusDays(1)), true, NOW);

        assertThat(plan.startable()).isTrue();
        assertThat(plan.recipients()).isEqualTo(3);
        assertThat(plan.content().name()).isEqualTo("Vendimia");
        assertThat(plan.content().shortDescription()).isEqualTo("Los mejores vinos");
        assertThat(plan.content().slug()).isEqualTo("vendimia");
    }

    @Test
    void startIsInclusiveAndEndIsExclusive() {
        assertThat(mailer.plan(campaign(NOW, NOW.plusDays(1)), true, NOW).startable()).isTrue();
        assertThat(mailer.plan(campaign(NOW.minusDays(1), NOW), true, NOW).notSent().code()).isEqualTo(Code.NOT_STARTED);
    }

    @Test
    void aCampaignThatHasNotStartedIsNotSent_andSaysWhy() {
        CampaignPublishMailer.Plan plan = mailer.plan(campaign(NOW.plusSeconds(1), NOW.plusDays(3)), true, NOW);

        assertThat(plan.startable()).isFalse();
        assertThat(plan.notSent().code()).isEqualTo(Code.NOT_STARTED);
        assertThat(plan.notSent().message()).contains("aún no está vigente").contains("No se enviará automáticamente");
        verifyNoInteractions(email, executor);
    }

    @Test
    void withoutPermissionNothingIsSent_evenIfEverythingElseIsFine() {
        CampaignPublishMailer.Plan plan = mailer.plan(campaign(NOW.minusDays(1), NOW.plusDays(1)), false, NOW);

        assertThat(plan.notSent().code()).isEqualTo(Code.NOT_ALLOWED);
        verifyNoInteractions(email, executor);
    }

    @Test
    void mailDisabledOrPromotionsBlockedOrNoRecipients_areReportedAndNothingIsSent() {
        CampaignEntity current = campaign(NOW.minusDays(1), NOW.plusDays(1));

        assertThat(new CampaignPublishMailer(users, email, properties(false, true), executor).plan(current, true, NOW).notSent().code())
                .isEqualTo(Code.MAIL_DISABLED);
        assertThat(new CampaignPublishMailer(users, email, properties(true, false), executor).plan(current, true, NOW).notSent().code())
                .isEqualTo(Code.PROMOTIONS_DISABLED);

        when(users.countMailAudience(Roles.ROLE_CUSTOMER)).thenReturn(0L);
        assertThat(mailer.plan(current, true, NOW).notSent().code()).isEqualTo(Code.NO_RECIPIENTS);
        verifyNoInteractions(email, executor);
    }

    @Test
    void launchReportsStartedWithRecipients_andRunsTheSendOnTheExecutor() {
        CampaignPublishMailer.Plan plan = mailer.plan(campaign(NOW.minusDays(1), NOW.plusDays(1)), true, NOW);

        var outcome = mailer.launch(plan);

        assertThat(outcome.code()).isEqualTo(Code.STARTED);
        assertThat(outcome.recipients()).isEqualTo(3);
    }

    @Test
    void ifTheSendCannotBeLaunched_itNeverThrows() {
        CampaignPublishMailer.Plan plan = mailer.plan(campaign(NOW.minusDays(1), NOW.plusDays(1)), true, NOW);
        doThrow(new java.util.concurrent.RejectedExecutionException("cola llena")).when(executor).execute(any());

        var outcome = mailer.launch(plan);

        assertThat(outcome.code()).isEqualTo(Code.COULD_NOT_START);
        assertThat(outcome.message()).contains("se publicó");
    }

    @Test
    void thePermissionIsReadFromTheAuthenticatedSession_notFromTheRequest() {
        assertThat(CampaignPublishMailer.currentUserCanSendEmail()).isFalse();

        authenticate("ROLE_EMPLOYEE", "CAMPAIGN_CREATE");
        assertThat(CampaignPublishMailer.currentUserCanSendEmail()).isFalse();

        authenticate("ROLE_ADMIN", "CAMPAIGN_SEND_EMAIL");
        assertThat(CampaignPublishMailer.currentUserCanSendEmail()).isTrue();
    }

    private static void authenticate(String... authorities) {
        var granted = java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("user", "n/a", granted));
    }

    // ------------------------------------------------------------------ descripcion breve

    @Test
    void shortDescription_keepsShortTextsAndCollapsesWhitespace() {
        assertThat(CampaignPublishMailer.shortDescription("  Hola \n\n  mundo  ")).isEqualTo("Hola mundo");
        assertThat(CampaignPublishMailer.shortDescription(null)).isEmpty();
        assertThat(CampaignPublishMailer.shortDescription("   ")).isEmpty();
    }

    @Test
    void shortDescription_neverExceedsAbout300Characters_andCutsAtAWord() {
        String text = "vino tinto ".repeat(80);

        String result = CampaignPublishMailer.shortDescription(text);

        assertThat(result).hasSizeLessThanOrEqualTo(301).endsWith("…");
        assertThat(result.substring(0, result.length() - 1)).endsWith("tinto");
    }

    @Test
    void shortDescription_cutsAnEnormousWordBruteForce() {
        String result = CampaignPublishMailer.shortDescription("x".repeat(1000));

        assertThat(result).hasSize(301).endsWith("…");
    }

    @Test
    void aTextOfExactly300CharactersIsNotTruncated() {
        String text = "a".repeat(300);

        assertThat(CampaignPublishMailer.shortDescription(text)).isEqualTo(text);
    }
}
