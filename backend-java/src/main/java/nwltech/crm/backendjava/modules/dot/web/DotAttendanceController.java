package nwltech.crm.backendjava.modules.dot.web;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.dot.application.DotAccess;
import nwltech.crm.backendjava.modules.dot.application.DotAttendance;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.companies.application.CompanyProfileService;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile({"dev","prod"})
public class DotAttendanceController {
    private final DotAccess access; private final DotAttendance attendance;private final RequestIdentity identity;private final BusinessCatalogService catalog;private final CompanyProfileService profiles;
    public DotAttendanceController(DotAccess access,DotAttendance attendance,RequestIdentity identity,BusinessCatalogService catalog,CompanyProfileService profiles){this.access=access;this.attendance=attendance;this.identity=identity;this.catalog=catalog;this.profiles=profiles;}
    @GetMapping("/api/ia/dot")
    public Object control(HttpServletRequest request){
        var account=identity.require(request);access.requireMaster(account);return attendance.status(account.companyId());
    }
    @PutMapping("/api/ia/dot")
    public Object toggle(HttpServletRequest request,@RequestBody Map<String,Object> data){
        var account=identity.require(request);access.requireMaster(account);
        if(!(data.get("ativo") instanceof Boolean value))throw CrmException.invalid("Informe o estado do MCP.");
        return attendance.toggle(account.companyId(),value);
    }
    @PostMapping("/api/dot/v1")
    public Object call(@RequestHeader(value="X-NWL-Dot-Token",required=false) String token,@RequestBody Map<String,Object> data) {
        String company=access.company(token);
        String op=Objects.toString(data.get("operacao"),"");
        if(!"status".equals(op))access.requireActive();
        String conversation=Objects.toString(data.get("conversa_id"),"");
        if(Set.of("historico","responder","encaminhar","retomar").contains(op)&&!conversation.matches("[0-9a-fA-F-]{36}"))throw CrmException.invalid("Conversa inválida.");
        long expected=data.get("mensagem_id") instanceof Number n?n.longValue():0;
        return switch(op){
            case "status"->attendance.status(company);
            case "contexto_empresa"->Map.of("perfil_publico",profiles.publicContext(company),"catalogo",catalog.context(company),"cadastrado",catalog.get(company).versao()>0);
            case "pendentes"->attendance.pending(company,data.get("limite") instanceof Number n?n.intValue():10);
            case "historico"->attendance.history(company,conversation);
            case "responder"->attendance.send(company,conversation,expected,Objects.toString(data.get("texto"),""));
            case "encaminhar"->{access.requireSend();yield attendance.handoff(company,conversation,expected,Objects.toString(data.get("motivo"),""));}
            case "retomar"->{access.requireSend();yield attendance.resume(company,conversation,expected);}
            default->throw CrmException.invalid("Operação não permitida.");
        };
    }
}
