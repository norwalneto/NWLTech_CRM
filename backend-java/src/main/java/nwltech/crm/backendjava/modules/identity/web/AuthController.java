package nwltech.crm.backendjava.modules.identity.web;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;

import jakarta.servlet.http.*;
import java.util.Map;
import java.time.Duration;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/auth","/revisao/api/auth"})
@Profile({"dev","prod"})
public class AuthController {
    private final AuthService auth;private final RequestIdentity identity;private final nwltech.crm.backendjava.modules.identity.application.ReviewRegistrationService registration;
    private final boolean secure;
    public AuthController(AuthService auth,RequestIdentity identity,nwltech.crm.backendjava.modules.identity.application.ReviewRegistrationService registration,@Value("${crm.cookie.secure:false}") boolean secure) {this.auth=auth;this.identity=identity;this.registration=registration;this.secure=secure;}
    public record Login(String email,String usuario,String senha) {}
    public record PasswordChange(String senha_atual,String nova_senha) {}
    private String cookie(String value,long age) {
        return ResponseCookie.from(AuthService.COOKIE,value).httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(Duration.ofSeconds(age)).build().toString();
    }
    @PostMapping("/login") ResponseEntity<?> login(@RequestBody Login body,HttpServletRequest req) {
        var result=auth.login(body.email()!=null?body.email():body.usuario(),body.senha(),req.getRemoteAddr(),identity.cookie(req),req.getRequestURI().startsWith("/revisao/"));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,cookie(result.token(),43200)).body(AccountView.from(result.account()));
    }
    @PostMapping("/registrar") @ResponseStatus(HttpStatus.CREATED) Object register(@RequestBody Login body,HttpServletRequest req){
        return registration.register(body.usuario(),body.senha(),req.getRemoteAddr());
    }
    @GetMapping("/sessao") Object session(HttpServletRequest req) {return AccountView.from(identity.require(req));}
    @PostMapping("/sair") ResponseEntity<Void> logout(HttpServletRequest req) {
        auth.logout(identity.cookie(req)); return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,cookie("",0)).build();
    }
    @PostMapping("/senha") ResponseEntity<Void> password(HttpServletRequest req,@RequestBody PasswordChange body) {
        auth.changePassword(identity.require(req),body.senha_atual(),body.nova_senha());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,cookie("",0)).build();
    }

    @Bean ApplicationRunner provisionLocalMaster(AuthService service,@Value("${crm.master.email:}") String email,
       @Value("${crm.master.password:}") String password) {return args -> service.provisionMaster(email,password);}
}







