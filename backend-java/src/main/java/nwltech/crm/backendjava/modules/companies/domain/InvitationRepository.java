package nwltech.crm.backendjava.modules.companies.domain;
import java.util.Optional;
public interface InvitationRepository{
    void replace(String issuerCompany,String email,String tokenHash,long expiresAt,long now);
    Optional<String> findValid(String tokenHash,long now);
    boolean consume(String tokenHash,long now);
}

