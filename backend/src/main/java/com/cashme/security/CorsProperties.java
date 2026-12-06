package com.cashme.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cashme.cors")
public record CorsProperties(List<String> allowedOrigins) {
}
