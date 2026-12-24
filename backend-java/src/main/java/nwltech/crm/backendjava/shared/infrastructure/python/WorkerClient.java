package nwltech.crm.backendjava.shared.infrastructure.python;


import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import nwltech.crm.backendjava.shared.web.CrmException;

@Component
@Profile({"dev","prod"})
public class WorkerClient {
    private final RestClient client;private final String token;
    public WorkerClient(@Value("${crm.worker.url}")String url,@Value("${crm.worker.token}")String token){
        URI uri=URI.create(url);if(!("http".equals(uri.getScheme())||"https".equals(uri.getScheme()))||uri.getHost()==null||uri.getUserInfo()!=null)throw new IllegalStateException("URL interna inválida.");
        this.token=token;
        var requestFactory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(185));
        this.client=RestClient.builder().baseUrl(url).requestFactory(requestFactory).build();
    }
    public Map<String,Object> search(Map<String,Object> data){return invoke("/internal/search",data);}
    public Map<String,Object> analyze(Map<String,Object> data){return invoke("/internal/ai/analyze",data);}
    private Map<String,Object> invoke(String path,Map<String,Object> data){
        if(token==null||token.length()<24)throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Configure o token interno do serviço Python.");
        try{
            var result=client.post().uri(path).header("Authorization","Bearer "+token).body(data)
                .retrieve().body(new ParameterizedTypeReference<Map<String,Object>>(){});
            if(result==null)throw new CrmException(HttpStatus.BAD_GATEWAY,"Serviço Python não retornou dados.");return result;
        }catch(RestClientResponseException e){
            throw switch(e.getStatusCode().value()){
                case 400,422 -> new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,"O worker rejeitou os dados enviados. Revise os campos e materiais.");
                case 401,403 -> new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"A autorização interna do worker ou a integração está desabilitada.");
                case 409 -> CrmException.conflict("A operação Python está desabilitada ou falta configuração.");
                case 429,503 -> new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"O serviço Python ou provedor atingiu um limite. Tente mais tarde.");
                default -> new CrmException(HttpStatus.BAD_GATEWAY,"O serviço Python não confirmou a operação.");
            };
        }catch(RestClientException e){throw new CrmException(HttpStatus.BAD_GATEWAY,"Serviço Python indisponível ou operação não autorizada.");}
    }
}





