package nwltech.crm.backendjava.modules.whatsapp.web;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService;
import nwltech.crm.backendjava.modules.whatsapp.application.ReviewChannelPolicy;
import nwltech.crm.backendjava.shared.web.CrmException;
@RestController
@RequestMapping({"/api/whatsapp","/revisao/api/whatsapp"})
@Profile({"dev","prod"})
public class MetaController{
    private final RequestIdentity auth;private final MetaChannelService meta;private final ReviewChannelPolicy review;
    public MetaController(RequestIdentity auth,MetaChannelService meta,ReviewChannelPolicy review){this.auth=auth;this.meta=meta;this.review=review;}
    private Account operator(HttpServletRequest req){
        Account a=auth.require(req);if(Set.of("master","owner").contains(a.role()))return a;
        if("reviewer".equals(a.role())){review.require(a);return a;}throw CrmException.forbidden();
    }
    private Map<String,Object> config(Account a){
        var view=new LinkedHashMap<>(meta.config(a.companyId()));
        view.put("canal_revisao_disponivel",review.available(a));view.put("canal_revisao_provisionado",review.provisioned(a));return view;
    }
    @GetMapping("/config") Object config(HttpServletRequest req){return config(auth.require(req));}
    @PostMapping("/config") Object save(HttpServletRequest req,@RequestBody Map<String,Object> body){
        Account a=auth.require(req);
        if("reviewer".equals(a.role())){if(body!=null&&!body.isEmpty())throw CrmException.invalid("O canal de revisão só usa configuração dedicada.");review.provision(a);}
        else if(a.master())meta.saveManual(a.companyId(),body);
        else throw CrmException.forbidden();return config(a);
    }
    @PostMapping("/config/canal") Object choose(HttpServletRequest req,@RequestBody Map<String,String> body){
        var a=operator(req);if(!"empresa".equals(body.get("canal")))throw CrmException.invalid("O CRM não compartilha canais de outras empresas.");return config(a);
    }
    @PostMapping("/config/testar") Object test(HttpServletRequest req){return meta.test(operator(req).companyId());}
    @PostMapping("/config/ativar-recebimento") Object activate(HttpServletRequest req){return meta.activate(operator(req).companyId());}
    @PostMapping("/enviar") Object send(HttpServletRequest req,@RequestBody Map<String,Object> body){
        var a=operator(req);if("reviewer".equals(a.role()))review.requireRecipient(a,body);return meta.send(a.companyId(),body,false);
    }
    @PostMapping("/enviar-template") Object sendTemplate(HttpServletRequest req,@RequestBody Map<String,Object> body){
        var a=operator(req);if("reviewer".equals(a.role()))review.requireRecipient(a,body);return meta.send(a.companyId(),body,true);
    }
    @GetMapping("/templates") Object templates(HttpServletRequest req,@RequestParam(defaultValue="false")boolean apenas_aprovados,@RequestParam(required=false)String status){return meta.catalogView(operator(req).companyId(),apenas_aprovados,status);}
    @PostMapping("/criar-template") Object create(HttpServletRequest req,@RequestBody Map<String,Object> body){return meta.createTemplate(operator(req).companyId(),body);}
}

