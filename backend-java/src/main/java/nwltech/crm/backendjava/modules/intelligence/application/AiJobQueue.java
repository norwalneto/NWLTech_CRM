package nwltech.crm.backendjava.modules.intelligence.application;
import java.util.*;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.intelligence.domain.*;
import nwltech.crm.backendjava.modules.whatsapp.domain.ChannelRepository;
@Service
@Profile({"dev","prod"})
public class AiJobQueue{
    private final AiJobRepository repository;private final AiSettingsRepository settings;private final ChannelRepository channels;
    private final boolean enabled,autoEnabled,signed;private final int dailyLimit;
    public AiJobQueue(AiJobRepository repository,AiSettingsRepository settings,ChannelRepository channels,
        @Value("${crm.ai.core-enabled:false}")boolean enabled,@Value("${crm.ai.daily-limit:20}")int dailyLimit,
        @Value("${crm.ai.auto-reply-enabled:false}")boolean autoEnabled,@Value("${crm.whatsapp.enabled:false}")boolean metaEnabled,@Value("${crm.whatsapp.app-secret:}")String secret){
        this.repository=repository;this.settings=settings;this.channels=channels;this.enabled=enabled;this.signed=!secret.isBlank();
        this.autoEnabled=autoEnabled&&metaEnabled&&signed;this.dailyLimit=Math.max(0,Math.min(100,dailyLimit));
    }
    public boolean available(){return enabled&&dailyLimit>0;}
    public boolean webhookSigned(){return signed;}
    public boolean companyEnabled(String company){return available()&&settings.find(company).filter(s->s.coreEnabled()&&s.hasCredential()).isPresent();}
    public boolean autoAvailable(String company){return autoEnabled&&dailyLimit>0&&channels.find(company).filter(c->c.verified()&&c.subscribed()).isPresent();}
    public boolean companyAutoEnabled(String company){return autoAvailable(company)&&settings.find(company).filter(s->s.automatic()&&s.hasCredential()).isPresent();}
    @Transactional public boolean enqueueReply(String company,String conversation,long messageId){
        if(!companyAutoEnabled(company))return false;
        return repository.enqueue(new AiJob(UUID.randomUUID().toString(),company,"RESPOSTA",conversation,"reply:"+conversation+":"+messageId),Instant.now().getEpochSecond(),dailyLimit);
    }
    @Transactional public void enqueue(String company,String kind,String entity,String key){
        if(companyEnabled(company))repository.enqueue(new AiJob(UUID.randomUUID().toString(),company,kind,entity,key),Instant.now().getEpochSecond(),dailyLimit);
    }
    public Optional<AiJob> claim(){return repository.claimNext();}
    @Transactional public void finish(AiJob j,Map<String,Object> output){
        String summary=Objects.toString(output.get("resumo"),"").strip(),next=Objects.toString(output.get("proxima_acao"),"").strip(),priority=Objects.toString(output.get("prioridade"),"NAO_DEFINIDA");
        if(summary.length()>4000)summary=summary.substring(0,4000);if(next.length()>1000)next=next.substring(0,1000);
        if(!Set.of("BAIXA","MEDIA","ALTA","URGENTE","NAO_DEFINIDA").contains(priority))priority="NAO_DEFINIDA";
        if(!summary.isBlank()||!next.isBlank())repository.saveInsight(new AiInsight(j.id(),j.company(),j.kind(),j.entity(),summary,next,priority,Instant.now().getEpochSecond()));
        repository.finish(j,"CONCLUIDO");
    }
    public void fail(AiJob j,String status){repository.finish(j,status);}
    public List<Map<String,Object>> results(String company){
        return repository.insights(company).stream().<Map<String,Object>>map(i->Map.of("tipo",i.kind(),"titulo",i.summary(),"resumo",i.summary(),"acao",i.nextAction(),"prioridade",i.priority(),"fonte","IA","quantidade",1,"entidade_id",i.entity(),"criado_em",i.createdEpoch())).toList();
    }
}

