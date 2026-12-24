package nwltech.crm.backendjava.modules.whatsapp.web;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.whatsapp.application.EmbeddedSignupService;
@RestController
@RequestMapping("/api/whatsapp/incorporado")
@Profile({"dev","prod"})
public class EmbeddedSignupController{
    private final RequestIdentity auth;private final EmbeddedSignupService signup;
    public EmbeddedSignupController(RequestIdentity auth,EmbeddedSignupService signup){this.auth=auth;this.signup=signup;}
    @PostMapping("/iniciar") Object start(HttpServletRequest req){return signup.start(auth.require(req),auth.cookie(req));}
    @PostMapping("/concluir") Object finish(HttpServletRequest req,@RequestBody Map<String,Object> body){return signup.finish(auth.require(req),auth.cookie(req),body);}
    @PostMapping("/selecionar-numero") Object choose(HttpServletRequest req,@RequestBody Map<String,Object> body){return signup.choose(auth.require(req),auth.cookie(req),body);}
}


