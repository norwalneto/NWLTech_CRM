package nwltech.crm.backendjava.modules.whatsapp.application;

import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.shared.domain.PhoneNumber;
import nwltech.crm.backendjava.shared.events.CrmDomainEvents;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class ConversationService{
    private final ConversationRepository repository;private final LeadService leads;private final TaskService tasks;private final CrmDomainEvents events;
    public ConversationService(ConversationRepository repository,LeadService leads,TaskService tasks,CrmDomainEvents events){this.repository=repository;this.leads=leads;this.tasks=tasks;this.events=events;}
    private Conversation require(String company,String id){return repository.find(company,id).orElseThrow(CrmException::notFound);}
    private Map<String,Object> message(Message m){
        var out=new LinkedHashMap<String,Object>();out.put("id",m.id());out.put("meta_id",m.metaId());out.put("direcao",m.direction());out.put("tipo",m.kind());out.put("texto",m.body());out.put("instante",m.eventTime());
        out.put("hora","");out.put("status",m.deliveryStatus());out.put("origem_anuncio",m.referralId());return out;
    }
    public List<Map<String,Object>> messages(String company,String id){require(company,id);return repository.messages(company,id).stream().map(this::message).toList();}
    private Map<String,Object> view(Conversation c,boolean summary){
        Message last=repository.latest(c.companyId(),c.id()).orElse(null);int unread=repository.unread(c.companyId(),c.id(),c.readId());
        var out=new LinkedHashMap<String,Object>();out.put("id",c.id());out.put("nome",c.name());out.put("telefone",c.phone());out.put("bsuid",c.bsuid());out.put("lead_id",c.leadId());
        out.put("ia_pausada",c.aiPaused());out.put("nao_lidas",unread);out.put("janela_24h",c.windowOpen());out.put("janela_expira_em",c.windowExpiry());
        out.put("ultima_mensagem",last==null?"":last.body());out.put("ultima_direcao",last==null?null:last.direction());out.put("ultimo_id",last==null?null:last.id());out.put("instante",last==null?0:last.eventTime());
        out.put("hora","");out.put("arquivada",c.archived());out.put("arquivada_em",c.archivedAt());out.put("motivo_arquivamento",c.archiveReason());
        if(!summary)out.put("mensagens",repository.messages(c.companyId(),c.id()).stream().map(this::message).toList());return out;
    }
    public Map<String,Object> detail(String company,String id){return view(require(company,id),false);}
    public List<Map<String,Object>> list(String company,String state,boolean summary){return repository.list(company,state).stream().map(c->view(c,summary)).toList();}
    @Transactional public void read(String company,String id,long message){require(company,id);if(!repository.containsMessage(company,id,message))throw CrmException.notFound();repository.markRead(company,id,message);}
    public void archive(String company,String id,boolean archived,String reason){reason=Objects.toString(reason,"");if(reason.length()>255)throw CrmException.invalid("Motivo muito longo.");
        if(!repository.archive(company,id,archived,archived?Instant.now().getEpochSecond():null,archived?reason:""))throw CrmException.notFound();}
    public void pause(String company,String id,boolean paused){if(!repository.pause(company,id,paused))throw CrmException.notFound();}
    public void delivery(String company,String metaId,String status){if(metaId!=null&&status!=null&&Set.of("sent","delivered","read","failed").contains(status))repository.delivery(company,metaId,status);}
    @Transactional public void lockCompany(String company){repository.lockCompany(company);}
    @Transactional public String record(String company,String phone,String bsuid,String name,String metaId,String direction,String kind,String text,long timestamp,String referral,boolean echo){
        repository.lockCompany(company);
        if(metaId==null||metaId.isBlank()||metaId.length()>200||!Set.of("received","sent").contains(direction))return null;
        var duplicate=repository.findByMetaId(company,metaId);if(duplicate.isPresent()){
            String id=duplicate.get().conversationId();if(echo){pause(company,id,true);delivery(company,metaId,"sent");}return id;
        }
        String canonical=PhoneNumber.canonical(phone),businessId=Objects.toString(bsuid,"");
        if((canonical==null&&businessId.isBlank())||businessId.length()>160)return null;
        String key=canonical!=null?"tel:"+canonical:"bsuid:"+businessId;
        var existing=repository.findContact(company,key,businessId);
        boolean inbound="received".equals(direction);
        String lead=canonical==null?null:inbound?leads.inbound(company,canonical,name):leads.findKnownContact(company,canonical).orElse(null);
        String id;
        if(existing.isEmpty()){
            id=UUID.randomUUID().toString();String display=name==null||name.isBlank()?Objects.toString(canonical,"Contato WhatsApp"):name;display=cut(display,255);
            repository.insert(new Conversation(id,company,key,Objects.toString(canonical,""),businessId,display,lead,0,false,null,"",false,0,0));
        }else{
            Conversation contact=existing.get();id=contact.id();
            // An outbound message can fill an empty association, not replace an existing one.
            if(lead==null||(!inbound&&contact.leadId()!=null))lead=contact.leadId();
            else repository.linkLead(company,id,lead);
            if(contact.phone().isBlank()&&canonical!=null)repository.linkPhone(company,id,key,canonical);
            if(contact.bsuid().isBlank()&&!businessId.isBlank())repository.linkBusinessId(company,id,businessId);
        }
        long instant=Math.min(Instant.now().getEpochSecond(),Math.max(0,timestamp));
        kind=cut(Objects.toString(kind,"unsupported"),40);text=cut(Objects.toString(text,""),12000);referral=cut(Objects.toString(referral,""),200);
        repository.insertMessage(new Message(0,company,id,metaId,direction,kind,text,instant,inbound?null:(echo?"sent":"accepted"),referral));
        repository.updateLastEvent(company,id,instant);
        if(inbound){
            repository.reopen(company,id,instant);String prefix="wa:"+id+":";
            if(!tasks.hasOpenWithPrefix(company,prefix))tasks.add(company,lead,"Acompanhar conversa do WhatsApp","Nova mensagem recebida; confira a necessidade e a próxima ação.","WHATSAPP",prefix+UUID.randomUUID(),null);
            long messageId=repository.findByMetaId(company,metaId).orElseThrow().id();events.incomingMessage(company,id,messageId,instant,kind);
        }else if(echo)pause(company,id,true);
        return id;
    }
    private String cut(String s,int max){return s.length()>max?s.substring(0,max):s;}
}


