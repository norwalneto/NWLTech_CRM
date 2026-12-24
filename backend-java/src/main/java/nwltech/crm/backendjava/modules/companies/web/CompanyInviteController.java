package nwltech.crm.backendjava.modules.companies.web;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.companies.application.InviteService;
@RestController
@RequestMapping("/api/empresas")
@Profile({"dev","prod"})
public class CompanyInviteController{
    private final RequestIdentity auth;private final InviteService invites;
    public CompanyInviteController(RequestIdentity auth,InviteService invites){this.auth=auth;this.invites=invites;}
    @PostMapping("/convites") @ResponseStatus(HttpStatus.CREATED) Object invite(HttpServletRequest req,@RequestBody Map<String,String> body){return invites.invite(auth.require(req),body.get("email"));}
    @PostMapping("/convites/aceitar") @ResponseStatus(HttpStatus.CREATED) Object accept(@RequestBody Map<String,String> body){return invites.accept(body.get("convite"),body.get("senha"),body.get("nome_empresa"));}
}


