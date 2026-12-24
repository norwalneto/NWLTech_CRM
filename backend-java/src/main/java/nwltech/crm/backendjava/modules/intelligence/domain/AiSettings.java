package nwltech.crm.backendjava.modules.intelligence.domain;
import java.util.Objects;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
public record AiSettings(String model,String instructions,String knowledge,String examples,String encryptedKey,boolean automatic,boolean coreEnabled){
    public AiSettings{
        model=Objects.toString(model,"").strip();
        if(!model.matches("[A-Za-z0-9._:-]{1,100}"))throw new DomainValidationException("Modelo inválido.");
        instructions=clean(instructions,5000);knowledge=clean(knowledge,10000);examples=clean(examples,10000);encryptedKey=Objects.toString(encryptedKey,"");
        if(encryptedKey.isBlank()){automatic=false;coreEnabled=false;}
    }
    public static AiSettings defaults(){return new AiSettings("gpt-5-mini","Atenda conforme as informações da empresa. Não invente preços ou prazos; diga quando precisar de confirmação humana.","","","",false,false);}
    private static String clean(String s,int max){s=Objects.toString(s,"").strip();if(s.length()>max)throw new DomainValidationException("Campo excede o limite.");return s;}
    public boolean hasCredential(){return !encryptedKey.isBlank();}
}

