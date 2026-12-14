package com.utn.vinoteca.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "emailTaskExecutor")
    public Executor emailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("email-");
        // Si la cola de correos se llena, el correo se descarta y se registra: la
        // excepcion por defecto llegaria hasta la operacion de negocio que lo pidio.
        executor.setRejectedExecutionHandler((task, pool) ->
                log.error("Cola de correos llena: se descarto un correo (tareas en cola: {})",
                        pool.getQueue().size()));
        // Al apagar la aplicacion se da un margen para terminar los envios en curso.
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }

    /**
     * Envio masivo de correos de campana: UN solo hilo que recorre los destinatarios de a uno (no se encolan miles de
     * tareas en {@code emailTaskExecutor}, cuya cola descartaria correos). La cola es corta y, si se llena, el envio se
     * rechaza con una excepcion que el servicio de campanas informa (no se descarta en silencio).
     */
    @Bean(name = "campaignEmailExecutor")
    public ThreadPoolTaskExecutor campaignEmailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(5);
        executor.setThreadNamePrefix("campaign-email-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
