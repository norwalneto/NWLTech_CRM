package nwltech.crm.backendjava.modules.whatsapp.web;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.intelligence.application.AiService;
import nwltech.crm.backendjava.shared.web.CrmException;

@RestController
@Profile({"dev","prod"})
public class WhatsAppController{
    private final RequestIdentity auth;private final ConversationService chats;private final AiService ai;
    public WhatsAppController(RequestIdentity auth,ConversationService chats,AiService ai){this.auth=auth;this.chats=chats;this.ai=ai;}
    private String company(HttpServletRequest req){return auth.require(req).companyId();}
    @GetMapping({"/api/whatsapp/conversas","/revisao/api/whatsapp/conversas"}) Object list(HttpServletRequest req,@RequestParam(defaultValue="false")boolean resumo,@RequestParam(defaultValue="ativas")String estado){
        var rows=chats.list(company(req),estado,resumo);return Map.of("sucesso",true,"total",rows.size(),"conversas",rows);
    }
    @GetMapping({"/api/whatsapp/conversas/{id}","/revisao/api/whatsapp/conversas/{id}"}) Object conversation(HttpServletRequest req,@PathVariable String id){return Map.of("sucesso",true,"conversa",chats.detail(company(req),id));}
    @PostMapping({"/api/whatsapp/conversas/{id}/ler","/revisao/api/whatsapp/conversas/{id}/ler"}) Object read(HttpServletRequest req,@PathVariable String id,@RequestBody Map<String,Object> data){
        if(!(data.get("mensagem_id")instanceof Number n))throw CrmException.invalid("Informe a mensagem.");
        String cid=company(req);chats.read(cid,id,n.longValue());return Map.of("conversa",chats.detail(cid,id));
    }
    @PutMapping({"/api/whatsapp/conversas/{id}/arquivamento","/revisao/api/whatsapp/conversas/{id}/arquivamento"}) Object archive(HttpServletRequest req,@PathVariable String id,@RequestBody Map<String,Object> data){
        String cid=company(req);if(!(data.get("arquivada") instanceof Boolean archived))throw CrmException.invalid("Informe a situação da conversa.");
        chats.archive(cid,id,archived,Objects.toString(data.get("motivo"),""));return Map.of("conversa",chats.detail(cid,id));
    }
    @PostMapping({"/api/ia/conversas/{id}/sugerir","/revisao/api/ia/conversas/{id}/sugerir"}) Object suggestion(HttpServletRequest req,@PathVariable String id){
        String cid=company(req);var messages=chats.messages(cid,id);var last=messages.subList(Math.max(0,messages.size()-14),messages.size());
        return ai.analyze(cid,last,"atendimento",Map.of("conversa_id",id));
    }
    @PatchMapping({"/api/ia/conversas/{id}","/revisao/api/ia/conversas/{id}"}) Object pause(HttpServletRequest req,@PathVariable String id,@RequestBody Map<String,Object> body){
        if(!(body.get("pausada")instanceof Boolean value))throw CrmException.invalid("Informe pausa.");
        chats.pause(company(req),id,value);return Map.of("pausada",value);
    }
}





