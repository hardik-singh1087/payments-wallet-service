package com.hardik.payments.infrastructure.messaging;

/** Publishes an event payload to a stream. Abstracted so the relay is testable without a broker. */
public interface EventPublisher {

  /** Publishes synchronously; throws if the event was not accepted. */
  void publish(String topic, String key, String payload);
}
