package nwltech.crm.backendjava.modules.mcpoauth.domain;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import nwltech.crm.backendjava.shared.web.CrmException;

public final class OAuthRules {
    private OAuthRules() {}
    public static final Set<String> SCOPES=Set.of("status:read","profile:read","crm:read","crm:write","whatsapp:read","whatsapp:write","buscador:execute");
    public static final Set<String> PROVIDERS=Set.of("claude","gemini","grok","chatgpt","other");
    private static final SecureRandom RANDOM=new SecureRandom();
    public static String randomToken(){byte[] bytes=new byte[32];RANDOM.nextBytes(bytes);return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
    private static byte[] digest(String value){try{return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    public static String hash(String value){return HexFormat.of().formatHex(digest(value));}
    public static boolean opaque(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{43}");}
    public static boolean pkce(String verifier,String expected){
        if(verifier==null||!verifier.matches("[A-Za-z0-9._~-]{43,128}")||!opaque(expected))return false;
        return MessageDigest.isEqual(Base64.getUrlEncoder().withoutPadding().encode(digest(verifier)),expected.getBytes(StandardCharsets.US_ASCII));
    }
    public static String scopes(String value){
        if(value==null||value.length()>160||value.isBlank())throw CrmException.invalid("Selecione ao menos uma permissão.");
        var input=new TreeSet<>(Arrays.asList(value.strip().split(" +")));
        if(!SCOPES.containsAll(input))throw CrmException.invalid("Permissão MCP inválida.");
        return String.join(" ",input);
    }
    public static boolean includes(String allowed,String requested){return Set.of(allowed.split(" ")).containsAll(Set.of(requested.split(" ")));}
    public static String redirect(String value){
        if(value==null||value.length()>1000||!value.equals(value.strip()))throw CrmException.invalid("URL de retorno inválida.");
        try{
            URI uri=URI.create(value);
            String host=uri.getHost();
            if(host==null||uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getRawQuery()!=null)throw new IllegalArgumentException();
            boolean loopback=Set.of("localhost","127.0.0.1","[::1]").contains(host.toLowerCase(Locale.ROOT));
            boolean tls="https".equals(uri.getScheme())&&!loopback&&(uri.getPort()==-1||uri.getPort()==443);
            // RFC 8252: native clients may use an exact registered HTTP loopback redirect on a fixed port.
            boolean nativeCallback="http".equals(uri.getScheme())&&loopback&&uri.getPort()>=1024&&uri.getPort()<=65535;
            if(!tls&&!nativeCallback)throw new IllegalArgumentException();
            return value;
        }catch(IllegalArgumentException e){throw CrmException.invalid("Informe a URL HTTPS exata ou o retorno local HTTP com porta fixa, sem parâmetros ou fragmentos.");}
    }
    public static String callback(String redirect,String code,String state){
        return redirect+"?code="+URLEncoder.encode(code,StandardCharsets.UTF_8)+"&state="+URLEncoder.encode(state,StandardCharsets.UTF_8);
    }
    public static String deny(String redirect,String state){
        return redirect+"?error=access_denied&state="+URLEncoder.encode(state,StandardCharsets.UTF_8);
    }
    public static String state(String value){
        if(value==null||value.isBlank()||value.length()>512||value.chars().anyMatch(Character::isISOControl))throw CrmException.invalid("Solicitação sem estado OAuth válido.");
        return value;
    }
}
