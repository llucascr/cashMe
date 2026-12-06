package com.cashme.common;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TimeConfig {

    /** Relógio único da aplicação; os testes trocam por um relógio fixo. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
