package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.util.Optional;
public interface ChannelRepository{
    record Channel(String companyId,String waba,String phone,String encryptedToken,boolean verified,boolean subscribed,Long expiresAt,String displayPhone,String verifiedName){}
    Optional<Channel> find(String company);
    Optional<String> companyFor(String waba,String phone);
    void reserve(String company,String waba,String phone,String encryptedToken,boolean verified);
    void markVerified(String company,String phone);
    void markSubscribed(String company);
    void setExpiry(String company,long expiry);
    void setIdentity(String company,String displayPhone,String verifiedName);
    class Conflict extends RuntimeException{}
}


