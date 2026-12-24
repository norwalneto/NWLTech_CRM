package nwltech.crm.backendjava.modules.identity.domain;
public interface JwtTokens{
    String issue(Account account,long expirationEpoch);
    Verified verify(String token);
    record Verified(String userId,String companyId,String role,long expiresAt){}
    class Invalid extends RuntimeException{}
}

