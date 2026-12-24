package nwltech.crm.backendjava.modules.intelligence.application;


import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;

@Configuration
@EnableScheduling
@Profile({"dev","prod"})
@ConditionalOnExpression("${crm.ai.core-enabled:false} or ${crm.ai.auto-reply-enabled:false}")
class AiSchedulingConfiguration{}

@Component
@Profile({"dev","prod"})
@ConditionalOnExpression("${crm.ai.core-enabled:false} or ${crm.ai.auto-reply-enabled:false}")
public class AiCoreRunner{
    private final AiJobQueue jobs;private final AiService ai;private final LeadService leads;private final ConversationService conversations;private final nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService meta;
    public AiCoreRunner(AiJobQueue jobs,AiService ai,LeadService leads,ConversationService conversations,nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService meta){this.jobs=jobs;this.ai=ai;this.leads=leads;this.conversations=conversations;this.meta=meta;}
    @Scheduled(fixedDelayString="${crm.ai.poll-ms:10000}")
    public void tick(){
        jobs.claim().ifPresent(job->{
            boolean auto="RESPOSTA".equals(job.kind());if(auto?!jobs.companyAutoEnabled(job.company()):!jobs.companyEnabled(job.company())){jobs.fail(job,"CANCELADO");return;}
            try{
                List<Map<String,Object>> messages=List.of();Map<String,Object> context=new LinkedHashMap<>();
                if("LEAD".equals(job.kind())){
                    var lead=new LinkedHashMap<>(leads.get(job.company(),job.entity()));
                    for(String field:List.of("telefone","whatsapp_link","endereco","place_id"))lead.remove(field);
                    context.put("lead",lead);
                }
                else if("CONVERSA".equals(job.kind())||auto){
                    var details=conversations.detail(job.company(),job.entity());
                    context.put("conversa_id",job.entity());context.put("lead_id",Objects.toString(details.get("lead_id"),""));
                    if(auto&&(!"received".equals(details.get("ultima_direcao"))||Boolean.TRUE.equals(details.get("ia_pausada"))||!Boolean.TRUE.equals(details.get("janela_24h"))||!job.eventKey().endsWith(":"+Objects.toString(details.get("ultimo_id"),"")))){jobs.fail(job,"CANCELADO");return;}
                    var all=conversations.messages(job.company(),job.entity());messages=all.subList(Math.max(0,all.size()-14),all.size());
                }else{jobs.fail(job,"CANCELADO");return;}
                var output=ai.analyze(job.company(),messages,auto?"atendimento":"insight",context);
                if(auto){
                    if(!jobs.companyAutoEnabled(job.company())){jobs.fail(job,"CANCELADO");return;}
                    long expected=Long.parseLong(job.eventKey().substring(job.eventKey().lastIndexOf(':')+1));
                    String reply=Objects.toString(output.get("resposta"),"").strip();
                    boolean handoff=Boolean.TRUE.equals(output.get("transferir"));
                    if(reply.isBlank()||reply.length()>4096){jobs.fail(job,"FALHOU");return;}
                    try{meta.sendAutomatic(job.company(),job.entity(),expected,reply,handoff);}
                    catch(RuntimeException e){if(handoff)conversations.pause(job.company(),job.entity(),true);throw e;}
                }
                // Insights do not perform actions; auto reply is separate, gated and bounded.
                jobs.finish(job,output);
            }catch(RuntimeException failure){jobs.fail(job,"FALHOU");}
        });
    }
}





