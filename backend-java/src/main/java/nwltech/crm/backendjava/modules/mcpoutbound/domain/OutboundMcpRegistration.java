package nwltech.crm.backendjava.modules.mcpoutbound.domain;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;

/** A catalog entry only. This type cannot open a network connection. */
public record OutboundMcpRegistration(String id, String nome, String url, boolean selecionado) {
    public static final int MAX_PER_COMPANY = 30;
    private static final Set<String> LOCAL_SUFFIXES = Set.of("localhost", "local", "internal", "lan", "home", "test", "invalid", "example", "onion");
    public static String validateName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isBlank() || name.length() > 100 || name.chars().anyMatch(Character::isISOControl))
            throw new DomainValidationException("Informe um nome de até 100 caracteres.");
        return name;
    }
    public static String validateUrl(String value) {
        String endpoint = value == null ? "" : value.strip();
        if (endpoint.length() > 1500 || endpoint.isBlank() ||
            endpoint.chars().anyMatch(c -> Character.isISOControl(c) || Character.isWhitespace(c)))
            throw invalidUrl();
        try {
            URI uri = URI.create(endpoint);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque() || uri.getUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getHost() == null ||
                (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawAuthority() == null)
                throw invalidUrl();
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            // Only DNS hostnames are retained; IP literals, local names, and optional ports are excluded.
            // Future connection execution must separately revalidate resolved addresses and redirects.
            if (!host.matches("(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?")
                || LOCAL_SUFFIXES.contains(host.substring(host.lastIndexOf('.') + 1)))
                throw invalidUrl();
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (path.startsWith("//") || path.contains("\\") || path.toLowerCase(Locale.ROOT).matches(".*%(?:5c|2f|00|0a|0d).*")) throw invalidUrl();
            return "https://" + host + path;
        } catch (IllegalArgumentException e) {
            throw invalidUrl();
        }
    }
    private static DomainValidationException invalidUrl() {
        return new DomainValidationException("Informe uma URL HTTPS pública, sem credenciais, parâmetros ou fragmentos (porta 443).");
    }
}
