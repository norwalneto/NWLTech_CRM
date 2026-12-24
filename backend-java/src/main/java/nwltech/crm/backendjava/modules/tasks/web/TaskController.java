package nwltech.crm.backendjava.modules.tasks.web;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.sql.Timestamp;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;

@RestController
@RequestMapping("/api/tarefas")
@Profile({"dev","prod"})
public class TaskController{
    private final RequestIdentity auth;private final TaskService tasks;
    public TaskController(RequestIdentity auth,TaskService tasks){this.auth=auth;this.tasks=tasks;}
    @GetMapping Object list(HttpServletRequest req){return Map.of("tarefas",tasks.list(auth.require(req).companyId()));}
    @PostMapping Object add(HttpServletRequest req,@RequestBody Map<String,String> in){
        var company=auth.require(req).companyId();String lead=in.get("lead_id");if(lead!=null&&lead.isBlank())lead=null;
        Timestamp due=null; if(in.get("vence_em")!=null&&!in.get("vence_em").isBlank())try{due=Timestamp.from(java.time.Instant.parse(in.get("vence_em")));}catch(java.time.format.DateTimeParseException e){throw nwltech.crm.backendjava.shared.web.CrmException.invalid("Data inválida.");}
        tasks.add(company,lead,in.get("titulo"),in.get("descricao"),"MANUAL",null,due);return Map.of("tarefas",tasks.list(company));
    }
    @PatchMapping("/{id}") Object change(HttpServletRequest req,@PathVariable String id,@RequestBody Map<String,String> in){
        String company=auth.require(req).companyId();tasks.change(company,id,in.get("status"));return Map.of("tarefas",tasks.list(company));
    }
}




