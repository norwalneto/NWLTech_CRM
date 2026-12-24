package nwltech.crm.backendjava.modules.whatsapp.domain;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Contrato público do cadastro incorporado já utilizado pelo CRM legado. */
public final class MetaWebhookContract {
    public static final String COMPANY_CALLBACK = "/api/webhooks/whatsapp/empresas";
    private static final byte[] LEGACY_CONTEXT = "NWL Tech webhook empresas v1".getBytes(StandardCharsets.UTF_8);
    private MetaWebhookContract() {}

    /** O Python anterior usava os bytes ASCII da chave Fernet, não a chave decodificada. */
    public static String verificationToken(String configured, String legacyFernetKey) {
        if (configured != null && !configured.isBlank()) return configured.strip();
        if (legacyFernetKey == null || legacyFernetKey.isBlank()) return "";
        String key = legacyFernetKey.strip();
        try {
            if (Base64.getUrlDecoder().decode(key).length != 32) return "";
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(LEGACY_CONTEXT));
        } catch (Exception invalid) { return ""; }
    }

    /** Preserva callback explicitamente configurado; o fallback mantém a URL legada. */
    public static String callback(String configured, String legacyOrigin) {
        try {
            if (configured != null && !configured.isBlank()) {
                String value = configured.strip();
                URI uri = URI.create(value);
                if (secure(uri) && uri.getRawQuery() == null && uri.getRawFragment() == null
                        && COMPANY_CALLBACK.equals(uri.getRawPath())) return value;
                return "";
            }
            if (legacyOrigin == null || legacyOrigin.isBlank()) return "";
            String value = legacyOrigin.strip().replaceAll("/+$", "");
            URI uri = URI.create(value);
            if (!secure(uri) || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null) return "";
            return value + COMPANY_CALLBACK;
        } catch (IllegalArgumentException invalid) { return ""; }
    }

    private static boolean secure(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
    }
}
