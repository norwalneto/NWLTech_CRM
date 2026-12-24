package nwltech.crm.backendjava.modules.leads.domain;

import java.time.LocalDateTime;
import java.util.*;
import nwltech.crm.backendjava.shared.domain.*;

public record Lead(String id,String companyId,String placeId,String name,String phone,String address,String city,String niche,String website,boolean hasSite,
                   double rating,String totalReviews,LeadStage stage,String notes,LocalDateTime createdAt){
    public Lead{
        Objects.requireNonNull(id);Objects.requireNonNull(companyId);Objects.requireNonNull(stage);Objects.requireNonNull(createdAt);
        placeId=clean(placeId,120);if(placeId.isBlank())placeId=null;
        name=clean(name,255);if(name.isBlank())throw new DomainValidationException("O nome do lead é obrigatório.");
        phone=clean(phone,60);address=clean(address,4000);city=clean(city,120);niche=clean(niche,120);website=clean(website,4000);
        totalReviews=clean(totalReviews,30);notes=clean(notes,12000);
        if(!Double.isFinite(rating)||rating<0)rating=0;
    }
    public static String clean(Object value,int limit){
        String text=Objects.toString(value,"").strip();if(text.length()>limit)throw new DomainValidationException("Campo excede o limite.");return text;
    }
    public static double parseRating(Object value){
        try{return Double.parseDouble(Objects.toString(value,"0"));}catch(NumberFormatException e){return 0;}
    }
    public static Lead create(String company,Map<String,Object> values){
        return new Lead(UUID.randomUUID().toString(),company,clean(values.get("place_id"),120),clean(values.get("nome"),255),clean(values.get("telefone"),60),
            clean(values.get("endereco"),4000),clean(values.get("cidade"),120),clean(values.get("nicho"),120),clean(values.get("website"),4000),
            Boolean.TRUE.equals(values.get("tem_site"))||!clean(values.get("website"),4000).isBlank(),parseRating(values.get("avaliacao")),clean(values.getOrDefault("total_avaliacoes","0"),30),LeadStage.parse(values.get("status_kanban")),clean(values.get("observacoes"),12000),LocalDateTime.now());
    }
    public Lead revise(Map<String,Object> patch){
        return new Lead(id,companyId,placeId,field(patch,"nome",name,255),field(patch,"telefone",phone,60),field(patch,"endereco",address,4000),
            field(patch,"cidade",city,120),field(patch,"nicho",niche,120),field(patch,"website",website,4000),patch.get("website")==null?hasSite:!clean(patch.get("website"),4000).isBlank(),rating,totalReviews,
            patch.get("status_kanban")==null?stage:LeadStage.parse(patch.get("status_kanban")),field(patch,"observacoes",notes,12000),createdAt);
    }
    private static String field(Map<String,Object> patch,String key,String fallback,int limit){return patch.get(key)==null?fallback:clean(patch.get(key),limit);}
    public String phoneKey(){return PhoneNumber.canonical(phone);}
    public String whatsappLink(){return PhoneNumber.whatsappLink(phone);}
    
}


