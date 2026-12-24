package nwltech.crm.backendjava.modules.identity.infrastructure;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.identity.domain.PasswordHasher;
@Component
@Profile({"dev","prod"})
public class Argon2CredentialHasher implements PasswordHasher{
    private final Argon2PasswordEncoder encoder=new Argon2PasswordEncoder(16,32,1,65536,3);
    private final Semaphore slots=new Semaphore(2);
    @Override public String encode(String value){if(!slots.tryAcquire())throw new Busy();try{return encoder.encode(value);}finally{slots.release();}}
    @Override public boolean matches(String value,String encoded){if(!slots.tryAcquire())throw new Busy();try{return encoder.matches(value,encoded);}finally{slots.release();}}
}


