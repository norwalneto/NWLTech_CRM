package nwltech.crm.backendjava.modules.identity.domain;
import java.util.Optional;
public interface OtpRepository{
    boolean issue(OtpChallenge code);
    boolean incrementAttempt(String key,long now);
    Optional<OtpChallenge> findValid(String key,long now);
    boolean consume(String key,String nonce,long now);
    void remove(String key,String nonce);
}

