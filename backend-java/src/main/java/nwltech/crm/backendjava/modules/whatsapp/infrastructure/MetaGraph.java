package nwltech.crm.backendjava.modules.whatsapp.infrastructure;


import java.util.*;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import nwltech.crm.backendjava.shared.web.CrmException;

@Component
@Profile({"dev","prod"})
public class MetaGraph implements nwltech.crm.backendjava.modules.whatsapp.domain.MetaGateway{
    private final RestClient http;private final String version;private final boolean enabled;
    public MetaGraph(@Value("${crm.whatsapp.enabled:false}")boolean enabled,@Value("${crm.whatsapp.version:}")String version){
        this.enabled=enabled;this.version=version;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7)).followRedirects(HttpClient.Redirect.NEVER).build());factory.setReadTimeout(Duration.ofSeconds(18));
        http=RestClient.builder().baseUrl("https://graph.facebook.com").requestFactory(factory).build();
    }
    public boolean enabled(){return enabled&&version.matches("v[0-9]{1,3}\\.[0-9]{1,2}");}
    public String version(){return version;}
    public void requireEnabled(){if(!enabled())throw new CrmException(HttpStatus.CONFLICT,"Integração Meta desabilitada no ambiente local.");}
    public Map<String,Object> get(String path,String token,Map<String,?> query){return call(HttpMethod.GET,path,token,query,null);}
    public Map<String,Object> post(String path,String token,Map<String,?> data){return call(HttpMethod.POST,path,token,Map.of(),data);}
    private Map<String,Object> call(HttpMethod method,String path,String token,Map<String,?> query,Map<String,?> payload){
        requireEnabled();
        if(!path.matches("[A-Za-z0-9_/]+")||path.contains("//"))throw CrmException.invalid("Recurso inválido.");
        try{
            var request=http.method(method).uri(builder->{builder.path("/"+version+"/"+path);query.forEach((k,v)->builder.queryParam(k,v));return builder.build();});
            if(token!=null&&!token.isBlank())request.header(HttpHeaders.AUTHORIZATION,"Bearer "+token);
            if(payload!=null)request.contentType(MediaType.APPLICATION_JSON).body(payload);
            var result=request.retrieve().body(new ParameterizedTypeReference<Map<String,Object>>(){});
            if(result==null||result.containsKey("error"))throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não confirmou a operação.");
            return result;
        }catch(RestClientException e){throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não confirmou a operação. Confira as permissões e a configuração.");}
    }
}




