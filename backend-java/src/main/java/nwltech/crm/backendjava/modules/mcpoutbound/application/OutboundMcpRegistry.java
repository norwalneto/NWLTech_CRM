package nwltech.crm.backendjava.modules.mcpoutbound.application;

import java.util.*;
import nwltech.crm.backendjava.modules.mcpoutbound.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile({"dev","prod"})
public class OutboundMcpRegistry {
    private final OutboundMcpRepository repository;
    public OutboundMcpRegistry(OutboundMcpRepository repository) { this.repository=repository; }

    /** No outbound tool execution or connection test is implemented. Selection is a saved preference. */
    public record View(List<OutboundMcpRegistration> registros,boolean execucao_habilitada) {}
    public View view(String company) { return new View(repository.list(company),false); }

    private OutboundMcpRegistration require(String company,String id) {
        return repository.list(company).stream().filter(r->r.id().equals(id)).findFirst().orElseThrow(CrmException::notFound);
    }
    private void rejectDuplicate(List<OutboundMcpRegistration> registrations,String id,String url) {
        if(registrations.stream().anyMatch(r->!r.id().equals(id)&&r.url().equals(url)))
            throw CrmException.conflict("Este endereço MCP já está cadastrado.");
    }

    @Transactional public View register(String company,String name,String endpoint) {
        String cleanName=OutboundMcpRegistration.validateName(name),url=OutboundMcpRegistration.validateUrl(endpoint);
        repository.lockCompany(company);
        var current=repository.list(company);
        if(current.size()>=OutboundMcpRegistration.MAX_PER_COMPANY)throw CrmException.invalid("Limite de 30 MCPs cadastrados.");
        rejectDuplicate(current,"",url);
        repository.create(company,new OutboundMcpRegistration(UUID.randomUUID().toString(),cleanName,url,false));
        return view(company);
    }
    @Transactional public View edit(String company,String id,String name,String endpoint) {
        String cleanName=OutboundMcpRegistration.validateName(name),url=OutboundMcpRegistration.validateUrl(endpoint);
        repository.lockCompany(company);
        var current=require(company,id);
        rejectDuplicate(repository.list(company),id,url);
        if(!repository.update(company,new OutboundMcpRegistration(id,cleanName,url,current.selecionado())))throw CrmException.notFound();
        // A replacement URL is not the same MCP and needs a new explicit selection.
        if(current.selecionado()&&!current.url().equals(url))repository.clearSelection(company);
        return view(company);
    }
    @Transactional public View select(String company,String id) {
        repository.lockCompany(company);
        require(company,id);
        repository.clearSelection(company);
        if(!repository.select(company,id))throw CrmException.notFound();
        return view(company);
    }
    @Transactional public View clear(String company) {
        repository.lockCompany(company);
        repository.clearSelection(company);
        return view(company);
    }
    @Transactional public View remove(String company,String id) {
        repository.lockCompany(company);
        require(company,id);
        if(!repository.remove(company,id))throw CrmException.notFound();
        return view(company);
    }
}
