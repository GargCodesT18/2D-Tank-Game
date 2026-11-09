package com.tankarena;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/** Deployment values never come from Host or forwarded headers supplied by a visitor. */
record WebConfiguration(boolean production, String bind, int port, String publicUrl,
                        int maxConnections, int maxRooms, Duration inviteLifetime,
                        Duration reconnectGrace) {
    WebConfiguration {
        if (port < 0 || port > 65535 || maxConnections < 1 || maxConnections > 128
                || maxRooms < 1 || maxRooms > 32 || inviteLifetime.isNegative()
                || inviteLifetime.isZero() || reconnectGrace.isNegative() || reconnectGrace.isZero())
            throw new IllegalArgumentException("Invalid web configuration");
        if (!production && !bind.equals("127.0.0.1"))
            throw new IllegalArgumentException("Development binds to loopback only");
        if (publicUrl != null) publicUrl = validateUrl(publicUrl, production);
        if (production && (publicUrl == null || port == 0))
            throw new IllegalArgumentException("Production requires PUBLIC_URL and PORT");
    }

    static WebConfiguration from(Map<String, String> env) {
        String mode = env.getOrDefault("TANKARENA_MODE", "development");
        if (!mode.equals("development") && !mode.equals("production"))
            throw new IllegalArgumentException("Invalid TANKARENA_MODE");
        boolean prod = mode.equals("production");
        if (prod && !"true".equals(env.get("TANKARENA_BEHIND_TLS_PROXY")))
            throw new IllegalArgumentException("Production requires a managed HTTPS proxy: set TANKARENA_BEHIND_TLS_PROXY=true");
        try {
            return new WebConfiguration(prod, env.getOrDefault("TANKARENA_WEB_BIND", prod ? "0.0.0.0" : "127.0.0.1"),
                    Integer.parseInt(env.getOrDefault("PORT", "8080")), env.get("TANKARENA_PUBLIC_URL"),
                    Integer.parseInt(env.getOrDefault("TANKARENA_MAX_CONNECTIONS", "48")),
                    Integer.parseInt(env.getOrDefault("TANKARENA_MAX_ROOMS", "8")),
                    Duration.ofMinutes(30), Duration.ofSeconds(45));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Invalid numeric web configuration");
        }
    }

    static WebConfiguration local(int port) {
        return new WebConfiguration(false, "127.0.0.1", port, null, 48, 8,
                Duration.ofMinutes(30), Duration.ofSeconds(45));
    }

    private static String validateUrl(String value, boolean production) {
        try {
            URI url = URI.create(value);
            String host = url.getHost();
            if (host == null || url.getRawUserInfo() != null || url.getRawQuery() != null
                    || url.getRawFragment() != null || !(url.getRawPath().isEmpty() || url.getRawPath().equals("/"))
                    || !(url.getScheme().equals("https") || !production && url.getScheme().equals("http"))
                    || url.getPort() == 0 || url.getPort() > 65535
                    || production && (!host.contains(".") || host.matches("[0-9.]+") || host.contains(":")
                    || host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".internal")))
                throw new IllegalArgumentException();
            boolean standardPort = url.getPort() == -1 || url.getScheme().equals("https") && url.getPort() == 443
                    || url.getScheme().equals("http") && url.getPort() == 80;
            return url.getScheme() + "://" + host.toLowerCase(java.util.Locale.ROOT) + (standardPort ? "" : ":" + url.getPort());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("PUBLIC_URL must be an HTTPS public origin without a path");
        }
    }
}
