package nwltech.crm.backendjava.modules.intelligence.application;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.shared.events.CrmDomainEvents;

@Component
@Profile({"dev","prod"})
public class IntelligenceEventHandler implements CrmDomainEvents{
    private final AiJobQueue jobs;
    public IntelligenceEventHandler(AiJobQueue jobs){this.jobs=jobs;}
    @Override public void leadCreated(String company,String lead){jobs.enqueue(company,"LEAD",lead,"lead:"+lead+":novo");}
    @Override public void leadStageChanged(String company,String lead,String stage){jobs.enqueue(company,"LEAD",lead,"lead:"+lead+":"+stage);}
    @Override public void incomingMessage(String company,String conversation,long id,long instant,String kind){
        boolean queued="text".equals(kind)&&jobs.enqueueReply(company,conversation,id);
        if(!queued)jobs.enqueue(company,"CONVERSA",conversation,"conversa:"+conversation+":"+(instant/300));
    }
}


