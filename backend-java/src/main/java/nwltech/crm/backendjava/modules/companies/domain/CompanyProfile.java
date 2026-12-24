package nwltech.crm.backendjava.modules.companies.domain;
import java.util.*;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;

public record CompanyProfile(String id,String name,String description,String website,String publicEmail,String publicPhone,String city,String registrationDocument){
    public CompanyProfile{
        name=clean(name,160);description=clean(description,12000);website=clean(website,255);publicEmail=clean(publicEmail,254);publicPhone=clean(publicPhone,60);city=clean(city,120);registrationDocument=clean(registrationDocument,40);
        if(name.isBlank())throw new DomainValidationException("Nome da empresa obrigatório.");
        if(!website.isBlank()&&!(website.startsWith("https://")||website.startsWith("http://")))throw new DomainValidationException("Informe o site com http:// ou https://.");
    }
    private static String clean(Object value,int size){String s=Objects.toString(value,"").strip();if(s.length()>size)throw new DomainValidationException("Campo excede o limite.");return s;}
    public CompanyProfile revise(Map<String,String> in){
        return new CompanyProfile(id,in.getOrDefault("nome",name),in.getOrDefault("descricao",description),in.getOrDefault("website",website),in.getOrDefault("email_publico",publicEmail),
            in.getOrDefault("telefone_publico",publicPhone),in.getOrDefault("cidade",city),in.getOrDefault("documento",registrationDocument));
    }
    public String customerContext(){
        return "Empresa: "+name+"\n"+description+"\nSite: "+website+"\nContato público: "+publicEmail+" "+publicPhone+"\nCidade: "+city;
    }
}

