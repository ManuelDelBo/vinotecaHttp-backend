package com.utn.vinoteca.features.user.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordRecoveryPropertiesTest {

    @Test
    void theRecoveryIsOffByDefault_andTheLimitIsThreePerHour() {
        PasswordRecoveryProperties defaults = new PasswordRecoveryProperties(false, 0);

        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.maxRequestsPerHourPerAccount()).isEqualTo(3);
    }

    @Test
    void aConfiguredLimitIsRespected() {
        assertThat(new PasswordRecoveryProperties(true, 5).maxRequestsPerHourPerAccount()).isEqualTo(5);
        assertThat(new PasswordRecoveryProperties(true, 5).enabled()).isTrue();
    }
}
