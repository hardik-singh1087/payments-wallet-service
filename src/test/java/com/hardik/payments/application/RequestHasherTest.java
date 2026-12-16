package com.hardik.payments.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RequestHasherTest {

  @Test
  void matchesTheKnownSha256OfAbc() {
    assertThat(RequestHasher.sha256("abc"))
        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
  }

  @Test
  void sameInputGivesSameHashAndDifferentInputGivesDifferentHash() {
    assertThat(RequestHasher.sha256("amount=500")).isEqualTo(RequestHasher.sha256("amount=500"));
    assertThat(RequestHasher.sha256("amount=500")).isNotEqualTo(RequestHasher.sha256("amount=501"));
  }
}
