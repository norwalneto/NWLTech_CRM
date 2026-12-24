package nwltech.crm.backendjava.modules.identity.infrastructure;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKey;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.identity.domain.*;

@Component
@Profile({"dev","prod"})
public class JjwtTokenAdapter implements JwtTokens{
    private static final String ISSUER="nwl-tech-crm-v2-local";
    private final SecretKey key;
    public JjwtTokenAdapter(@Value("${crm.jwt.secret:}")String secret){
        byte[] bytes;
        // For local development only, an ephemeral key is safe and invalidates sessions on restart.
        // Configure a stable 32-byte key outside Git when persistence of sessions is desired.
        if(secret.isBlank()){bytes=new byte[32];new SecureRandom().nextBytes(bytes);}
        else{try{bytes=Base64.getDecoder().decode(secret);}catch(IllegalArgumentException e){throw new IllegalStateException("JWT secret deve ser Base64.");}
            if(bytes.length!=32)throw new IllegalStateException("JWT secret deve ter 32 bytes.");}
        this.key=Keys.hmacShaKeyFor(bytes);
    }
    @Override public String issue(Account a,long expiry){
        return Jwts.builder().issuer(ISSUER).subject(a.id()).id(UUID.randomUUID().toString()).issuedAt(Date.from(Instant.now()))
           .expiration(Date.from(Instant.ofEpochSecond(expiry))).claim("empresa_id",a.companyId()).claim("papel",a.role())
           .signWith(key,Jwts.SIG.HS256).compact();
    }
    @Override public Verified verify(String token){
        if(token==null||token.length()>4096)throw new Invalid();
        try{
            Jws<Claims> signed=Jwts.parser().requireIssuer(ISSUER).verifyWith(key).build().parseSignedClaims(token);
            Claims c=signed.getPayload();Date exp=c.getExpiration(),issued=c.getIssuedAt();
            if(!"HS256".equals(signed.getHeader().getAlgorithm())||exp==null||issued==null||c.getId()==null||c.getSubject()==null||
                issued.toInstant().isAfter(Instant.now().plusSeconds(30)))throw new Invalid();
            return new Verified(c.getSubject(),c.get("empresa_id",String.class),c.get("papel",String.class),exp.toInstant().getEpochSecond());
        }catch(JwtException|IllegalArgumentException e){throw new Invalid();}
    }
}


