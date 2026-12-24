package nwltech.crm.backendjava.modules.leads.web;
import nwltech.crm.backendjava.modules.leads.application.LeadService;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;

@RestController
@RequestMapping({"/api/leads","/revisao/api/leads"})
@Profile({"dev","prod"})
public class LeadController {
    private final LeadService leads;private final RequestIdentity auth;
    public LeadController(LeadService leads,RequestIdentity auth){this.leads=leads;this.auth=auth;}
    private String company(HttpServletRequest req){return auth.require(req).companyId();}
    private List<Map<String,Object>> all(String company){return leads.list(company,null,null,null,false);}
    @GetMapping Object list(HttpServletRequest req,@RequestParam(required=false)String status,@RequestParam(required=false)String cidade,
      @RequestParam(required=false)String nicho,@RequestParam(defaultValue="false")boolean apenas_sem_site){
        var rows=leads.list(company(req),status,cidade,nicho,apenas_sem_site);return Map.of("total",rows.size(),"leads",rows);
    }
    @GetMapping("/{id}") Object detail(HttpServletRequest req,@PathVariable String id){
        return Map.of("sucesso",true,"lead",leads.get(company(req),id));
    }
    @PostMapping Object add(HttpServletRequest req,@RequestBody Map<String,Object> body){
        String company=company(req);String id=leads.add(company,body);
        return Map.of("sucesso",true,"lead",leads.get(company,id),"resumo",Map.of("inseridos",1,"duplicados_ignorados",0),"leads",all(company));
    }
    @RequestMapping(path="/{id}",method={RequestMethod.PUT,RequestMethod.PATCH}) Object edit(HttpServletRequest req,@PathVariable String id,@RequestBody Map<String,Object> body){
        String company=company(req);return Map.of("sucesso",true,"lead",leads.update(company,id,body),"leads",all(company));
    }
    @DeleteMapping("/{id}") Object delete(HttpServletRequest req,@PathVariable String id){
        String company=company(req);leads.delete(company,id);return Map.of("sucesso",true,"leads",all(company));
    }
    @DeleteMapping("/limpar-sem-telefone") Object clean(HttpServletRequest req){
        String company=company(req);return Map.of("sucesso",true,"removidos",leads.deleteWithoutPhone(company),"leads",all(company));
    }
    @GetMapping("/exportar/csv") ResponseEntity<String> csv(HttpServletRequest req){
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
           .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=leads.csv").body(leads.csv(company(req)));
    }
}





