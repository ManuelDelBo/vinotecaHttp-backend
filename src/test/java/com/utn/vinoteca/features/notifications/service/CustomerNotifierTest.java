package com.utn.vinoteca.features.notifications.service;

import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerNotifierTest {

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final CustomerNotifier notifier = new CustomerNotifier(
            notifications, users, mock(OrderRepository.class), mock(PlatformTransactionManager.class));

    @Test
    void waitsForTheCommit_andAFailureDoesNotReachTheBusinessOperation() {
        when(users.isVerifiedWithRole(any(), any())).thenThrow(new IllegalStateException("base caida"));
        TransactionSynchronizationManager.initSynchronization();
        try {
            notifier.passwordChanged(new UserEntity());
            verifyNoInteractions(users, notifications);

            List<TransactionSynchronization> pending = TransactionSynchronizationManager.getSynchronizations();
            assertThatCode(() -> pending.forEach(TransactionSynchronization::afterCommit)).doesNotThrowAnyException();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
