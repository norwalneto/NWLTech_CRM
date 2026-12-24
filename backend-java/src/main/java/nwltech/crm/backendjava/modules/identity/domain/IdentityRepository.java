package nwltech.crm.backendjava.modules.identity.domain;
import java.util.Optional;
public interface IdentityRepository{
    boolean masterExists();
    Optional<UserCredentials> findByEmail(String email);
    Optional<UserCredentials> findByUserId(String id);
    void createCompanyAndUser(UserCredentials user,String companyName);
    Optional<Account> findSession(String hash,long now);
    void createSession(String hash,String uid,long expiresAt);
    void revokeSession(String hash);
    void revokeExpiredSessions(long now);
    void updatePassword(String uid,String passwordHash);
    boolean replacePassword(String uid,String expectedHash,String newHash);
    void revokeUserSessions(String uid);
    class Conflict extends RuntimeException{}
}


