package nwltech.crm.backendjava.modules.dashboard.web;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.dashboard.application.DashboardService;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.http.HttpStatus;
@RestController
@Profile({"dev","prod"})
public class CoreController{
    private final RequestIdentity auth;private final DashboardService dashboard;private final AuthService identities;
    public CoreController(RequestIdentity auth,DashboardService dashboard,AuthService identities){this.auth=auth;this.dashboard=dashboard;this.identities=identities;}
    @GetMapping("/") Object health(){return Map.of("status","online","versao","refatoracao-java");}
    @GetMapping("/readyz") Object ready(){dashboard.verifyReadiness();if(!identities.masterConfigured())throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"O acesso administrativo ainda precisa ser configurado.");return Map.of("status","pronto");}
    @GetMapping({"/api/status","/revisao/api/status"}) Object status(HttpServletRequest req){auth.require(req);dashboard.verifyStorage();return Map.of("status","online","banco_railway_conectado",false,"banco_local_conectado",true);}
    @GetMapping("/api/painel") Object panel(HttpServletRequest req){return dashboard.panel(auth.require(req).companyId());}
}





