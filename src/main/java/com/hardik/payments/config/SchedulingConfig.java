package com.hardik.payments.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables scheduled jobs (the outbox relay). Off under the "test" profile so tests drive them. */
@Configuration
@EnableScheduling
@Profile("!test")
public class SchedulingConfig {}
