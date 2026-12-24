package nwltech.crm.backendjava.modules.companies.application;
import java.util.*;
import java.io.ByteArrayInputStream;
import javax.imageio.ImageIO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.companies.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
@Service
@Profile({"dev","prod"})
public class CompanyProfileService{
    private final CompanyRepository repository;
    public CompanyProfileService(CompanyRepository repository){this.repository=repository;}
    private CompanyProfile find(String id){return repository.find(id).orElseThrow(CrmException::notFound);}
    public String publicContext(String id){return find(id).customerContext();}
    public Map<String,Object> view(String id){
        CompanyProfile c=find(id);var out=new LinkedHashMap<String,Object>();
        out.put("id",id);out.put("nome",c.name());out.put("descricao",c.description());out.put("website",c.website());out.put("email_publico",c.publicEmail());out.put("telefone_publico",c.publicPhone());
        out.put("cidade",c.city());out.put("documento",c.registrationDocument());out.put("tem_logo",repository.hasLogo(id));return out;
    }
    @Transactional public Map<String,Object> update(String id,Map<String,String> body){repository.update(find(id).revise(body));return view(id);}
    public CompanyRepository.Logo logo(String id){return repository.findLogo(id).orElseThrow(CrmException::notFound);}
    @Transactional public void saveLogo(String id,String mime,byte[] bytes){
        if(bytes.length==0||bytes.length>524288||!Set.of("image/png","image/jpeg").contains(mime))throw CrmException.invalid("Use PNG ou JPEG de até 512 KB.");
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
            if(input==null)throw CrmException.invalid("Imagem inválida.");
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw CrmException.invalid("Imagem inválida.");
            var reader=readers.next();try{reader.setInput(input);String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if((mime.equals("image/png")&&!format.equals("png"))||(mime.equals("image/jpeg")&&!format.equals("jpeg"))||reader.getWidth(0)>2048||reader.getHeight(0)>2048)throw CrmException.invalid("Formato ou dimensões inválidas.");
                // Validate the pixel payload as well as the header before persisting.
                if(reader.read(0)==null)throw CrmException.invalid("Imagem inválida.");
            }finally{reader.dispose();}
        }catch(java.io.IOException e){throw CrmException.invalid("Imagem inválida.");}
        repository.saveLogo(id,new CompanyRepository.Logo(mime,bytes));
    }
    public void removeLogo(String id){repository.removeLogo(id);}
}


