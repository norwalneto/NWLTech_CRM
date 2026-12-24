package nwltech.crm.backendjava.modules.identity.domain;
import java.time.Instant;
import java.util.Objects;
public record UserCredentials(Account account,String passwordHash,boolean active,Long expiresAt){
    public UserCredentials{Objects.requireNonNull(account);Objects.requireNonNull(passwordHash);}
    public boolean usableAt(long now){return active&&(expiresAt==null||expiresAt>now);}
}

