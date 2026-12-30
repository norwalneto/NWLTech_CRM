package nwltech.crm.backendjava.modules.mcpoutbound.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.mcpoutbound.application.OutboundMcpRegistry;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/empresa/mcp-externos")
@Profile({"dev","prod"})
public class OutboundMcpController {
    private final RequestIdentity auth;
    private final OutboundMcpRegistry registry;
    public OutboundMcpController(RequestIdentity auth,OutboundMcpRegistry registry){this.auth=auth;this.registry=registry;}
    public record Input(String nome,String url) {}

    private String company(HttpServletRequest request) {
        var account=auth.require(request);
        if(!Set.of("master","owner").contains(account.role()))throw CrmException.forbidden();
        return account.companyId();
    }
    @GetMapping public OutboundMcpRegistry.View list(HttpServletRequest req){return registry.view(company(req));}
    @PostMapping public OutboundMcpRegistry.View create(HttpServletRequest req,@RequestBody Input body){
        return registry.register(company(req),body.nome(),body.url());
    }
    @PutMapping("/{id}") public OutboundMcpRegistry.View update(HttpServletRequest req,@PathVariable("id") String id,@RequestBody Input body){
        return registry.edit(company(req),id,body.nome(),body.url());
    }
    @PostMapping("/{id}/selecionar") public OutboundMcpRegistry.View select(HttpServletRequest req,@PathVariable("id") String id){
        return registry.select(company(req),id);
    }
    @PostMapping("/selecao/limpar") public OutboundMcpRegistry.View clear(HttpServletRequest req){return registry.clear(company(req));}
    @DeleteMapping("/{id}") public OutboundMcpRegistry.View remove(HttpServletRequest req,@PathVariable("id") String id){
        return registry.remove(company(req),id);
    }
}
