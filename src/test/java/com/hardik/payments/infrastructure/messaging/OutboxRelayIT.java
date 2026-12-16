package com.hardik.payments.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.hardik.payments.application.PaymentEventTypes;
import com.hardik.payments.domain.OutboxEvent;
import com.hardik.payments.repository.OutboxRepository;
import com.hardik.payments.support.AbstractIntegrationTest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** The relay publishes unpublished rows and marks them, verified with a recording publisher. */
@Import(OutboxRelayIT.RecordingPublisherConfig.class)
class OutboxRelayIT extends AbstractIntegrationTest {

  @Autowired OutboxRelay relay;
  @Autowired OutboxRepository outbox;
  @Autowired RecordingPublisher publisher;

  @TestConfiguration
  static class RecordingPublisherConfig {
    @Bean
    @Primary
    RecordingPublisher recordingPublisher() {
      return new RecordingPublisher();
    }
  }

  static class RecordingPublisher implements EventPublisher {
    final List<String> payloads = new CopyOnWriteArrayList<>();
    volatile boolean failing = false;

    @Override
    public void publish(String topic, String key, String payload) {
      if (failing) {
        throw new IllegalStateException("broker unavailable");
      }
      payloads.add(payload);
    }
  }

  @BeforeEach
  void reset() {
    publisher.failing = false;
    publisher.payloads.clear();
  }

  @Test
  void publishesUnpublishedRowsAndMarksThem() {
    UUID id = saveUnpublishedEvent();

    int published = relay.publishBatch();

    assertThat(published).isGreaterThanOrEqualTo(1);
    assertThat(publisher.payloads).anyMatch(p -> p.contains(id.toString()));
    assertThat(outbox.findById(id).orElseThrow().getPublishedAt()).isNotNull();
  }

  @Test
  void aFailingPublisherLeavesTheRowUnpublishedForTheNextPoll() {
    UUID id = saveUnpublishedEvent();
    publisher.failing = true;

    int published = relay.publishBatch();

    assertThat(published).isZero();
    assertThat(outbox.findById(id).orElseThrow().getPublishedAt()).isNull();

    publisher.failing = false; // broker recovers; the same row is retried
    relay.publishBatch();
    assertThat(outbox.findById(id).orElseThrow().getPublishedAt()).isNotNull();
    assertThat(publisher.payloads).anyMatch(p -> p.contains(id.toString()));
  }

  private UUID saveUnpublishedEvent() {
    UUID id = UUID.randomUUID();
    OutboxEvent row = new OutboxEvent();
    row.setId(id);
    row.setAggregateType("PAYMENT");
    row.setAggregateId(UUID.randomUUID());
    row.setEventType(PaymentEventTypes.SUCCEEDED);
    row.setPayload("{\"eventId\":\"" + id + "\"}");
    row.setCreatedAt(Instant.now());
    outbox.save(row);
    return id;
  }
}
