package nwltech.crm.backendjava.modules.mcpoauth.web;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpOAuthService;
import nwltech.crm.backendjava.shared.web.CrmException;

@RestController
@Profile({"dev","prod"})
@RequestMapping("/api/mcp")
public class McpOAuthController {
    private final RequestIdentity auth;private final McpOAuthService oauth;
    public McpOAuthController(RequestIdentity auth,McpOAuthService oauth){this.auth=auth;this.oauth=oauth;}
    @GetMapping("/clients") Object list(HttpServletRequest req){return oauth.list(auth.require(req));}
    @PostMapping("/clients") Object register(HttpServletRequest req,@RequestBody Map<String,String> fields){return oauth.register(auth.require(req),fields);}
    @PostMapping("/clients/{id}/search-permission") ResponseEntity<Void> allowSearch(HttpServletRequest req,@PathVariable String id){oauth.allowSearch(auth.require(req),id);return ResponseEntity.noContent().build();}
    @DeleteMapping("/clients/{id}") ResponseEntity<Void> revoke(HttpServletRequest req,@PathVariable String id){oauth.revoke(auth.require(req),id);return ResponseEntity.noContent().build();}
    @PostMapping("/consent/preview") Object preview(HttpServletRequest req,@RequestBody Map<String,String> fields){return oauth.preview(auth.require(req),fields);}
    @PostMapping("/consent") Object consent(HttpServletRequest req,@RequestBody Map<String,String> fields){return oauth.consent(auth.require(req),fields);}
    @PostMapping(path="/oauth/token",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Object> token(@RequestParam Map<String,String> fields){
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(oauth.token(fields));}
        catch(CrmException e){String error=Set.of("invalid_grant","unsupported_grant_type").contains(e.getMessage())?e.getMessage():"invalid_request";return ResponseEntity.status(e.status()==HttpStatus.SERVICE_UNAVAILABLE?503:400).cacheControl(CacheControl.noStore()).body(Map.of("error",error));}
    }
    @PostMapping("/oauth/resource") Object resource(@RequestHeader(value="Authorization",required=false)String authorization,@RequestBody Map<String,Object> fields){
        if(!fields.keySet().stream().allMatch(Set.of("operation","arguments")::contains)||!(fields.get("operation") instanceof String operation))throw CrmException.invalid("Operação inválida.");
        Map<String,Object> args=new LinkedHashMap<>();
        Object supplied=fields.get("arguments");
        if(supplied!=null){
            if(!(supplied instanceof Map<?,?> map)||map.size()>25)throw CrmException.invalid("Argumentos inválidos.");
            for(var entry:map.entrySet()){if(!(entry.getKey() instanceof String key)||key.length()>80)throw CrmException.invalid("Argumentos inválidos.");args.put(key,entry.getValue());}
        }
        return oauth.resourceAccess(authorization,operation,args);
    }
}
