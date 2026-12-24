package nwltech.crm.backendjava.modules.identity.application;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class ReviewRegistrationService{
    private final AuthService auth;
    private final boolean enabled;
    public ReviewRegistrationService(AuthService auth,@Value("${crm.demo.signup:false}")boolean enabled){this.auth=auth;this.enabled=enabled;}
    public Map<String,Object> register(String username,String password,String ip){
        if(!enabled)throw CrmException.forbidden();
        auth.throttle("review-signup-ip:"+ip,25);
        var reviewer=auth.createReviewer(username,password);
        return Map.of("usuario",reviewer.email());
    }
}

