package nwltech.crm.backendjava.modules.whatsapp.domain;
public sealed interface MetaWebhookEvent permits MetaWebhookEvent.Chat,MetaWebhookEvent.Delivery{
    String waba();String phoneId();
    record Chat(String waba,String phoneId,String contact,String bsuid,String name,String metaId,String direction,String kind,String text,long instant,String referral,boolean echo) implements MetaWebhookEvent{}
    record Delivery(String waba,String phoneId,String metaId,String status) implements MetaWebhookEvent{}
}

