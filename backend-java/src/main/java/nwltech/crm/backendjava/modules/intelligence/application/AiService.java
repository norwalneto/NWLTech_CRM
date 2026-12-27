package nwltech.crm.backendjava.modules.intelligence.application;
import java.util.*;
import java.nio.charset.*;
import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.shared.security.SecretVault;
import nwltech.crm.backendjava.modules.intelligence.domain.*;
import nwltech.crm.backendjava.modules.companies.application.CompanyProfileService;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.dashboard.application.DashboardService;
@Service
@Profile({"dev","prod"})
public class AiService{
    private final AiSettingsRepository repository;private final SecretVault vault;private final IntelligenceEngine engine;private final AiJobQueue jobs;private final CompanyProfileService profiles;private final DashboardService dashboard;private final BusinessCatalogService catalog;
    public AiService(AiSettingsRepository repository,SecretVault vault,IntelligenceEngine engine,AiJobQueue jobs,CompanyProfileService profiles,DashboardService dashboard,BusinessCatalogService catalog){
        this.repository=repository;this.vault=vault;this.engine=engine;this.jobs=jobs;this.profiles=profiles;this.dashboard=dashboard;this.catalog=catalog;
    }
    private AiSettings settings(String company){return repository.find(company).orElse(AiSettings.defaults());}
    public Map<String,Object> config(String company){
        AiSettings s=settings(company);var out=new LinkedHashMap<String,Object>();
        out.put("modelo",s.model());out.put("instrucoes",s.instructions());out.put("conhecimento",s.knowledge());out.put("exemplos",s.examples());out.put("chave_configurada",s.hasCredential());
        out.put("origem_chave",s.hasCredential()?"crm":"");out.put("automatica",jobs.companyAutoEnabled(company));out.put("webhook_assinado",jobs.webhookSigned());out.put("automatica_disponivel",jobs.autoAvailable(company));
        out.put("core_automatico",s.coreEnabled());out.put("core_disponivel",jobs.available());return out;
    }
    @Transactional public Object save(String company,Map<String,Object> request){
        AiSettings old=settings(company);String key=old.encryptedKey();
        if(Boolean.TRUE.equals(request.get("remover_chave")))key="";
        else if(request.get("chave_api")!=null){
            String raw=Objects.toString(request.get("chave_api"),"").strip();if(!raw.matches("sk-[A-Za-z0-9_-]{16,512}"))throw CrmException.invalid("Chave inválida.");key=vault.seal(company+":openai",raw);
        }
        boolean core=Boolean.TRUE.equals(request.getOrDefault("core_automatico",old.coreEnabled()))&&!key.isBlank();
        boolean automatic=Boolean.TRUE.equals(request.getOrDefault("automatica",old.automatic()))&&!key.isBlank();
        if(core&&!jobs.available())throw CrmException.conflict("IA proativa desabilitada neste ambiente.");
        if(automatic&&!jobs.autoAvailable(company))throw CrmException.conflict("Valide o canal e habilite a automação antes de ativar.");
        AiSettings next=new AiSettings(Objects.toString(request.getOrDefault("modelo",old.model()),""),Objects.toString(request.getOrDefault("instrucoes",old.instructions()),""),
            Objects.toString(request.getOrDefault("conhecimento",old.knowledge()),""),Objects.toString(request.getOrDefault("exemplos",old.examples()),""),key,automatic,core);
        repository.save(company,next);return config(company);
    }
    private Map<String,Object> publicMaterial(AiMaterial m){return Map.of("id",m.id(),"nome",m.name(),"tamanho",m.byteCount(),"criado_em",m.createdAt().toString());}
    public List<Map<String,Object>> materials(String company){return repository.materials(company).stream().map(this::publicMaterial).toList();}
    @Transactional public Map<String,Object> upload(String company,String filename,byte[] bytes){
        String safe=java.text.Normalizer.normalize(Objects.toString(filename,"").strip(),java.text.Normalizer.Form.NFC);
        boolean unsafeName=safe.codePoints().anyMatch(c->Character.getType(c)==Character.CONTROL||Character.getType(c)==Character.FORMAT||Character.getType(c)==Character.LINE_SEPARATOR||Character.getType(c)==Character.PARAGRAPH_SEPARATOR);
        if(safe.length()>120||safe.contains("/")||safe.contains("\\")||unsafeName||!safe.toLowerCase(Locale.ROOT).matches(".+\\.(md|txt)"))throw new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,"Escolha um arquivo .md ou .txt com nome válido.");
        if(bytes.length>131072)throw new CrmException(HttpStatus.PAYLOAD_TOO_LARGE,"Cada arquivo pode ter até 128 KB.");
        Charset encoding=StandardCharsets.UTF_8;int offset=0;
        if(bytes.length>=2&&((bytes[0]&255)==255&&(bytes[1]&255)==254||(bytes[0]&255)==254&&(bytes[1]&255)==255))encoding=StandardCharsets.UTF_16;
        else if(bytes.length>=3&&(bytes[0]&255)==239&&(bytes[1]&255)==187&&(bytes[2]&255)==191)offset=3;
        String decoded;
        try{decoded=encoding.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,offset,bytes.length-offset)).toString().replace("\r\n","\n").replace('\r','\n').strip();}
        catch(CharacterCodingException e){throw new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,"Salve o arquivo como texto UTF-8 e tente novamente.");}
        boolean control=decoded.codePoints().anyMatch(c->c<32&&c!=9&&c!=10||c>=127&&c<=159);
        if(decoded.isEmpty()||control)throw new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,"Escolha um arquivo de texto com conteúdo legível.");
        AiMaterial m=new AiMaterial(UUID.randomUUID().toString(),safe,bytes.length,decoded,LocalDateTime.now());
        var result=repository.addMaterial(company,m,12);
        if(result==AiSettingsRepository.AddResult.DUPLICATE)throw CrmException.conflict("Já existe um material com esse nome.");
        if(result==AiSettingsRepository.AddResult.LIMIT)throw CrmException.conflict("Limite de 12 materiais.");
        return publicMaterial(repository.findMaterial(company,m.id()).orElseThrow());
    }
    public void remove(String company,String id){if(!repository.removeMaterial(company,id))throw CrmException.notFound();}
    public Map<String,Object> analyze(String company,List<Map<String,Object>> messages,String mode,Map<String,Object> context){
        AiSettings s=settings(company);String key=vault.open(company+":openai",s.encryptedKey());
        if(key.isBlank())throw CrmException.conflict("Cadastre sua chave na área de IA.");
        Map<String,Object> input=new LinkedHashMap<>();input.put("api_key",key);input.put("modelo",s.model());input.put("instrucoes",s.instructions());
        String knowledge=profiles.publicContext(company)+"\n"+s.knowledge();input.put("conhecimento",knowledge.length()>20000?knowledge.substring(0,20000):knowledge);input.put("exemplos",s.examples());
        var materials=new ArrayList<>(repository.materials(company).stream().map(m->Map.of("nome",m.name(),"conteudo",m.content())).toList());
        var business=catalog.get(company);String commercial=business.customerContext();if(!commercial.isBlank())materials.addFirst(Map.of("nome","perfil-comercial-empresa.md","conteudo",commercial));
        input.put("materiais",materials);
        input.put("mensagens",messages);input.put("modo",mode);var commercialContext=new LinkedHashMap<>(context);if(!business.summary().isBlank())commercialContext.put("perfil_comercial",business.summary());input.put("contexto",commercialContext);
        var output=engine.analyze(input);var safe=new LinkedHashMap<String,Object>();
        for(String field:List.of("resposta","transferir","materiais_consultados","resumo","prioridade","proxima_acao","dados_lead"))if(output.containsKey(field))safe.put(field,output.get(field));
        if(!(safe.get("resposta") instanceof String)||!(safe.get("transferir") instanceof Boolean))throw new CrmException(HttpStatus.BAD_GATEWAY,"Resultado de IA inválido.");
        return safe;
    }
    public List<Map<String,Object>> priorities(String company){
        List<Map<String,Object>> result=new ArrayList<>();var panel=dashboard.panel(company);
        int tasks=((Number)panel.get("tarefas_abertas")).intValue();
        Object stages=panel.get("etapas");int leads=stages instanceof Map<?,?> m&&m.get("NOVO") instanceof Number n?n.intValue():0;
        if(tasks>0)result.add(Map.of("tipo","TAREFAS","titulo","Tarefas aguardando acompanhamento","quantidade",tasks,"prioridade","ALTA","fonte","REGRA","acao","Abrir tarefas"));
        if(leads>0)result.add(Map.of("tipo","LEADS","titulo","Novas oportunidades para qualificar","quantidade",leads,"prioridade","MEDIA","fonte","REGRA","acao","Abrir leads"));
        result.addAll(jobs.results(company));return result;
    }
}



