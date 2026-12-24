package nwltech.crm.backendjava.shared.security;
import nwltech.crm.backendjava.shared.web.CrmException;


import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@Profile({"dev","prod"})
public class SecretVault{
    private final String encodedKey;private final SecureRandom random=new SecureRandom();
    public SecretVault(@Value("${crm.vault.key:}")String key){encodedKey=key;}
    private SecretKeySpec key(){
        try{byte[] k=Base64.getDecoder().decode(encodedKey);if(k.length==32)return new SecretKeySpec(k,"AES");}
        catch(IllegalArgumentException ignored){}
        throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Configure CRM_V2_VAULT_KEY com 32 bytes em Base64.");
    }
    public String seal(String scope,String plaintext){
        if(plaintext==null||plaintext.isBlank())return "";
        try{byte[] nonce=new byte[12];random.nextBytes(nonce);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(),new GCMParameterSpec(128,nonce));c.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
            byte[] enc=c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));byte[] joined=Arrays.copyOf(nonce,nonce.length+enc.length);System.arraycopy(enc,0,joined,nonce.length,enc.length);return Base64.getEncoder().encodeToString(joined);
        }catch(CrmException e){throw e;}catch(Exception e){throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível proteger a credencial.");}
    }
    public String open(String scope,String text){
        if(text==null||text.isBlank())return "";
        try{byte[] raw=Base64.getDecoder().decode(text);if(raw.length<29)throw new IllegalArgumentException();Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Arrays.copyOf(raw,12)));c.updateAAD(scope.getBytes(StandardCharsets.UTF_8));return new String(c.doFinal(Arrays.copyOfRange(raw,12,raw.length)),StandardCharsets.UTF_8);}
        catch(CrmException e){throw e;}catch(Exception e){throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Credencial indisponível.");}
    }
}




