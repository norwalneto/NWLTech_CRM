package nwltech.crm.backendjava.modules.leads.application;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.leads.domain.*;
import nwltech.crm.backendjava.shared.domain.PhoneNumber;
import nwltech.crm.backendjava.shared.events.CrmDomainEvents;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class LeadService implements LeadLookup{
    private final LeadRepository repository;
    private final CrmDomainEvents events;
    public LeadService(LeadRepository repository,CrmDomainEvents events){this.repository=repository;this.events=events;}
    public static String phoneKey(String phone){return PhoneNumber.canonical(phone);}
    private Map<String,Object> view(Lead l){
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("id",l.id());m.put("place_id",l.placeId());m.put("nome",l.name());m.put("telefone",l.phone());m.put("whatsapp_link",l.whatsappLink());m.put("endereco",l.address());
        m.put("cidade",l.city());m.put("nicho",l.niche());m.put("website",l.website());m.put("tem_site",l.hasSite());m.put("avaliacao",l.rating());m.put("total_avaliacoes",l.totalReviews());
        m.put("status_kanban",l.stage().name());m.put("observacoes",l.notes());m.put("criado_em",l.createdAt().toString());return m;
    }
    public List<Map<String,Object>> list(String company,String status,String city,String niche,boolean noSite){
        LeadStage stage=status==null||status.isBlank()?null:LeadStage.parse(status);
        return repository.find(company,stage,city,niche,noSite).stream().map(this::view).toList();
    }
    private Lead aggregate(String company,String id){return repository.findById(company,id).orElseThrow(CrmException::notFound);}
    @Override public Map<String,Object> get(String company,String id){return view(aggregate(company,id));}
    @Override public boolean exists(String company,String id){return repository.findById(company,id).isPresent();}
    /** A known contact in this tenant can be linked without creating a new lead. */
    public Optional<String> findKnownContact(String company,String phone){
        String key=PhoneNumber.canonical(phone);
        return key==null?Optional.empty():repository.findByPhone(company,key).map(Lead::id);
    }
    @Transactional public String add(String company,Map<String,Object> in){return addInternal(company,in,true);}
    @Transactional public String importLead(String company,Map<String,Object> in){return addInternal(company,in,false);}
    private String addInternal(String company,Map<String,Object> in,boolean analyze){
        Lead lead=Lead.create(company,in);
        try{repository.insert(lead);}catch(LeadRepository.Conflict e){throw CrmException.conflict("Lead já cadastrado nesta empresa.");}
        if(analyze&&lead.placeId()==null)events.leadCreated(company,lead.id());return lead.id();
    }
    @Transactional public String inbound(String company,String phone,String name){
        String key=PhoneNumber.canonical(phone);if(key==null)throw CrmException.invalid("Contato sem telefone.");
        var existing=repository.findByPhone(company,key);if(existing.isPresent())return existing.get().id();
        try{return addInternal(company,Map.of("nome",name==null||name.isBlank()?phone:name,"telefone",phone),false);}
        catch(CrmException e){if(e.status().value()!=409)throw e;return repository.findByPhone(company,key).orElseThrow(()->e).id();}
    }
    @Transactional public Map<String,Object> update(String company,String id,Map<String,Object> patch){
        Lead old=aggregate(company,id),updated=old.revise(patch);
        try{repository.update(updated);}catch(LeadRepository.Conflict e){throw CrmException.conflict("Telefone já cadastrado nesta empresa.");}
        if(old.stage()!=updated.stage())events.leadStageChanged(company,id,updated.stage().name());
        return view(aggregate(company,id));
    }
    @Transactional public void delete(String company,String id){if(!repository.delete(company,id))throw CrmException.notFound();}
    @Transactional public int deleteWithoutPhone(String company){return repository.deleteWithoutPhone(company);}
    private String csvCell(Object value){
        String s=Objects.toString(value,"");if(!s.isEmpty()&&"=+-@\t\r\n".indexOf(s.charAt(0))>=0)s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
    public String csv(String company){
        List<String> headers=List.of("id","place_id","nome","telefone","whatsapp_link","endereco","cidade","nicho","website","tem_site","avaliacao","total_avaliacoes","status_kanban","observacoes","criado_em");
        StringBuilder out=new StringBuilder("\uFEFF").append(String.join(",",headers)).append("\r\n");
        for(var row:list(company,null,null,null,false))out.append(headers.stream().map(k->csvCell(row.get(k))).collect(java.util.stream.Collectors.joining(","))).append("\r\n");
        return out.toString();
    }
}


