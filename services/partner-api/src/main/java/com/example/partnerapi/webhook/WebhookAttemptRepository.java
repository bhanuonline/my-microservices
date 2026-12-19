package com.example.partnerapi.webhook;

import org.springframework.data.jpa.repository.JpaRepository;

/** Attempt log persistence. */
public interface WebhookAttemptRepository extends JpaRepository<WebhookAttempt, Long> {
}
