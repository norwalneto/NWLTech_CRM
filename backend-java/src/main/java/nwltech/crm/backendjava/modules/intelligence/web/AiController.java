package nwltech.crm.backendjava.modules.intelligence.web;
import nwltech.crm.backendjava.modules.intelligence.application.AiService;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.modules.leads.application.LeadService;

@RestController
@RequestMapping({"/api/ia","/revisao/api/ia"})
@Profile({"dev","prod"})
public class AiController{
    private final RequestIdentity auth;private final AiService ai;private final LeadService leads;
    public AiController(RequestIdentity auth,AiService ai,LeadService leads){this.auth=auth;this.ai=ai;this.leads=leads;}
    private String company(HttpServletRequest req){return auth.require(req).companyId();}
    @GetMapping("/config") Object config(HttpServletRequest req){return ai.config(company(req));}
    @PutMapping("/config") Object save(HttpServletRequest req,@RequestBody Map<String,Object> body){
        var account=auth.require(req);if("reviewer".equals(account.role())&&Boolean.TRUE.equals(body.get("automatica")))throw CrmException.forbidden();
        return ai.save(account.companyId(),body);
    }
    @GetMapping("/materiais") Object materials(HttpServletRequest req){return Map.of("materiais",ai.materials(company(req)));}
    @PostMapping(path="/materiais",consumes=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    ResponseEntity<?> upload(HttpServletRequest req,@RequestHeader("X-CRM-File-Name")String filename)throws java.io.IOException{
        String cid=company(req),decoded;
        try{decoded=URLDecoder.decode(filename,StandardCharsets.UTF_8);}catch(IllegalArgumentException ex){throw CrmException.invalid("Nome inválido.");}
        byte[] bytes=req.getInputStream().readNBytes(131073);
        return ResponseEntity.status(201).body(Map.of("material",ai.upload(cid,decoded,bytes)));
    }
    @DeleteMapping("/materiais/{id}") Object remove(HttpServletRequest req,@PathVariable String id){ai.remove(company(req),id);return Map.of("sucesso",true);}
    @PostMapping("/testar") Object test(HttpServletRequest req,@RequestBody Map<String,String> body){
        String msg=body.getOrDefault("mensagem","").strip();
        if(msg.isBlank()||msg.length()>2000)throw CrmException.invalid("Informe uma mensagem de até 2000 caracteres.");
        return ai.analyze(company(req),List.of(Map.of("direcao","received","tipo","text","texto",msg)),"atendimento",Map.of("simulacao",true));
    }
    @GetMapping("/insights") Object insights(HttpServletRequest req){return Map.of("insights",ai.priorities(company(req)));}
    @PostMapping("/insights") Object insight(HttpServletRequest req,@RequestBody Map<String,String> body){
        String cid=company(req),leadId=body.get("lead_id");Map<String,Object> context=new LinkedHashMap<>();
        if(leadId!=null&&!leadId.isBlank()){
            var lead=new LinkedHashMap<>(leads.get(cid,leadId));
            for(String field:List.of("telefone","whatsapp_link","endereco","place_id"))lead.remove(field);
            context.put("lead",lead);
        }
        context.put("indicadores",ai.priorities(cid));
        return ai.analyze(cid,List.of(),"insight",context);
    }
}







