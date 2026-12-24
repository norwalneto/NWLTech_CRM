package nwltech.crm.backendjava.modules.identity.infrastructure;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.domain.Account;
@Component
@Profile({"dev","prod"})
public class RequestIdentity{
    private final AuthService auth;
    public RequestIdentity(AuthService auth){this.auth=auth;}
    public static String readToken(HttpServletRequest req){
        String cookie=null;if(req.getCookies()!=null)for(Cookie c:req.getCookies())if(AuthService.COOKIE.equals(c.getName())){if(cookie!=null)return null;cookie=c.getValue();}
        String authorization=req.getHeader("Authorization"),bearer=authorization!=null&&authorization.startsWith("Bearer ")?authorization.substring(7):null;
        if(cookie!=null&&bearer!=null&&!cookie.equals(bearer))return null;
        return cookie!=null?cookie:bearer;
    }
    public String cookie(HttpServletRequest request){return readToken(request);}
    public Account require(HttpServletRequest req){return auth.authenticateToken(readToken(req));}
}

