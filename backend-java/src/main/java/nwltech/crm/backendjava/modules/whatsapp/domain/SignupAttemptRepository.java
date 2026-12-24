package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.util.Optional;
public interface SignupAttemptRepository{
    boolean create(String key,String user,String session,String phase,String encryptedSelection,long now,long expires);
    Optional<String> consume(String key,String user,String session,String phase,long now);
}

