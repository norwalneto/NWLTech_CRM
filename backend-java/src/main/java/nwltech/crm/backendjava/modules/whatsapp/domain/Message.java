package nwltech.crm.backendjava.modules.whatsapp.domain;
public record Message(long id,String companyId,String conversationId,String metaId,String direction,String kind,String body,long eventTime,String deliveryStatus,String referralId){}

