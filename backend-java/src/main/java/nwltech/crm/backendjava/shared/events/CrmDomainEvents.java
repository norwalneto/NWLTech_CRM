package nwltech.crm.backendjava.shared.events;
/** Port for durable internal work caused by changes in the CRM. No network calls in emitters. */
public interface CrmDomainEvents{
    void leadCreated(String companyId,String leadId);
    void leadStageChanged(String companyId,String leadId,String stage);
    void incomingMessage(String companyId,String conversationId,long messageId,long receivedAt,String kind);
}

