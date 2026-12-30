package nwltech.crm.backendjava.modules.mcpoauth.application;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.*;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.companies.application.CompanyProfileService;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
import nwltech.crm.backendjava.modules.dashboard.application.DashboardService;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Business-only MCP tools. The OAuth dispatcher resolves and validates the company before calling this service.
 * No arbitrary endpoints, domain credentials, account administration or deletion operations are exposed. */
@Service
@Profile({"dev","prod"})
public class McpBusinessTools {
    private static final String READ="crm:read", WRITE="crm:write";
    private static final Set<String> READS=Set.of("painel_crm","listar_leads","consultar_lead","listar_tarefas","consultar_tarefa","consultar_perfil_empresa","consultar_perfil_comercial");
    private static final Set<String> WRITES=Set.of("criar_lead","atualizar_lead","mover_lead","criar_tarefa","atualizar_status_tarefa","atualizar_perfil_empresa","atualizar_perfil_comercial");
    private static final Set<String> STAGES=Set.of("NOVO","PENDENTE","CONTATO","FECHADO","PERDIDO");
    private static final Set<String> TASK_STATES=Set.of("ABERTA","CONCLUIDA","CANCELADA");
    private static final Map<String,Integer> LEAD_FIELDS=Map.of("nome",255,"telefone",60,"endereco",4000,"cidade",120,"nicho",120,"website",4000,"observacoes",12000);
    private static final Map<String,Integer> PROFILE_FIELDS=Map.of("nome",160,"descricao",12000,"website",255,"email_publico",254,"telefone_publico",60,"cidade",120);
    private static final Map<String,Integer> CATALOG_FIELDS=Map.of("segmento",200,"publico",500,"regioes",500,"horarios",500,"garantias",1000,"regras",2000);
    private final DashboardService dashboard;
    private final LeadService leads;
    private final TaskService tasks;
    private final CompanyProfileService profiles;
    private final BusinessCatalogService catalog;

    public McpBusinessTools(DashboardService dashboard,LeadService leads,TaskService tasks,CompanyProfileService profiles,BusinessCatalogService catalog){
        this.dashboard=dashboard;this.leads=leads;this.tasks=tasks;this.profiles=profiles;this.catalog=catalog;
    }

    public static String scopeFor(String operation){
        if(operation==null)return null;
        if(READS.contains(operation))return READ;
        if(WRITES.contains(operation))return WRITE;
        return null;
    }

    public Object execute(String company,String operation,Map<String,Object> args){
        if(company==null||company.isBlank()||scopeFor(operation)==null)throw CrmException.forbidden();
        if(args==null)throw bad();
        return switch(operation){
            case "painel_crm" -> {only(args);yield dashboard.panel(company);}
            case "listar_leads" -> listLeads(company,args);
            case "consultar_lead" -> {only(args,"id");yield leads.get(company,uuid(args,"id"));}
            case "criar_lead" -> createLead(company,args);
            case "atualizar_lead" -> updateLead(company,args);
            case "mover_lead" -> moveLead(company,args);
            case "listar_tarefas" -> listTasks(company,args);
            case "consultar_tarefa" -> {only(args,"id");yield task(company,uuid(args,"id"));}
            case "criar_tarefa" -> createTask(company,args);
            case "atualizar_status_tarefa" -> changeTask(company,args);
            case "consultar_perfil_empresa" -> {only(args);yield publicProfile(company);}
            case "atualizar_perfil_empresa" -> updateProfile(company,args);
            case "consultar_perfil_comercial" -> readCatalog(company,args);
            case "atualizar_perfil_comercial" -> updateCatalog(company,args);
            default -> throw CrmException.forbidden();
        };
    }

    private Object listLeads(String company,Map<String,Object> args){
        only(args,"status","cidade","nicho","apenas_sem_site","limite","inicio");
        String stage=optionalEnum(args,"status",STAGES);
        var rows=leads.list(company,stage,optionalText(args,"cidade",120),optionalText(args,"nicho",120),flag(args,"apenas_sem_site"));
        // Only return the fields needed to identify a lead. Full notes via consultar_lead.
        var items=rows.stream().map(r->fields(r,"id","nome","telefone","cidade","nicho","website","status_kanban","tem_site")).toList();
        return page("leads",items,args);
    }

    private Object createLead(String company,Map<String,Object> args){
        allowFields(args,LEAD_FIELDS,"status_kanban");
        requiredText(args,"nome",255);
        Map<String,Object> data=patch(args,LEAD_FIELDS);
        if(args.containsKey("status_kanban"))data.put("status_kanban",requiredEnum(args,"status_kanban",STAGES));
        // Use the CRM import path to avoid unexpectedly starting a paid AI analysis on creation.
        String id=leads.importLead(company,data);
        return Map.of("sucesso",true,"lead",leads.get(company,id));
    }

    private Object updateLead(String company,Map<String,Object> args){
        allowFields(args,LEAD_FIELDS,"id");
        String id=uuid(args,"id");
        Map<String,Object> edit=patch(args,LEAD_FIELDS);
        requirePatch(edit);
        if(edit.containsKey("nome"))requiredText(args,"nome",255);
        return Map.of("sucesso",true,"lead",leads.update(company,id,edit));
    }

    private Object moveLead(String company,Map<String,Object> args){
        only(args,"id","status_kanban");
        // Records the actual stage; never approves an offer or creates a payment.
        return Map.of("sucesso",true,"lead",leads.update(company,uuid(args,"id"),Map.of("status_kanban",requiredEnum(args,"status_kanban",STAGES))));
    }

    private Object listTasks(String company,Map<String,Object> args){
        only(args,"status","limite","inicio");
        String status=optionalEnum(args,"status",TASK_STATES);
        var rows=tasks.list(company).stream().filter(r->status==null||status.equals(r.get("status"))).map(r->
            fields(r,"id","lead_id","titulo","vence_em","status","origem","criado_em")).toList();
        return page("tarefas",rows,args);
    }

    private Map<String,Object> task(String company,String id){
        return tasks.list(company).stream().filter(r->id.equals(r.get("id"))).findFirst().orElseThrow(CrmException::notFound);
    }

    private Object createTask(String company,Map<String,Object> args){
        only(args,"titulo","descricao","lead_id","vence_em","chave_requisicao");
        String lead=args.containsKey("lead_id")?uuid(args,"lead_id"):null;
        String dedupe="mcp:"+uuid(args,"chave_requisicao");
        String title=requiredText(args,"titulo",255);
        String description=optionalText(args,"descricao",12000);
        Timestamp due=null;
        if(args.containsKey("vence_em")){
            try{due=Timestamp.from(Instant.parse(requiredText(args,"vence_em",40)));}catch(DateTimeParseException|ArithmeticException e){throw bad();}
        }
        tasks.add(company,lead,title,description==null?"":description,"MANUAL",dedupe,due);
        return Map.of("sucesso",true,"mensagem","Tarefa registrada ou já existente para esta chave. Consulte a lista de tarefas.");
    }

    private Object changeTask(String company,Map<String,Object> args){
        only(args,"id","status");
        String id=uuid(args,"id");
        tasks.change(company,id,requiredEnum(args,"status",TASK_STATES));
        return Map.of("sucesso",true,"tarefa",task(company,id));
    }

    private Map<String,Object> publicProfile(String company){
        return fields(profiles.view(company),"nome","descricao","website","email_publico","telefone_publico","cidade","tem_logo");
    }

    private Object updateProfile(String company,Map<String,Object> args){
        allowFields(args,PROFILE_FIELDS);
        Map<String,Object> edit=patch(args,PROFILE_FIELDS);requirePatch(edit);
        if(edit.containsKey("nome"))requiredText(args,"nome",160);
        Map<String,String> safe=new LinkedHashMap<>();
        edit.forEach((k,v)->safe.put(k,(String)v));
        profiles.update(company,safe);
        // Never echo the internal registration document or tenant's id.
        return Map.of("sucesso",true,"perfil",publicProfile(company));
    }

    private Object readCatalog(String company,Map<String,Object> args){
        only(args,"limite","inicio");
        BusinessCatalog c=catalog.get(company);
        var items=new ArrayList<Map<String,Object>>();
        for(BusinessCatalog.Item i:c.itens()){
            Map<String,Object> v=new LinkedHashMap<>();
            v.put("id",i.id());v.put("tipo",i.tipo());v.put("nome",i.nome());v.put("categoria",i.categoria());
            v.put("marca",i.marca());v.put("modelo",i.modelo());v.put("codigo",i.codigo());v.put("descricao",i.descricao());v.put("unidade",i.unidade());
            v.put("modalidade_preco",i.modalidade_preco());v.put("preco",i.preco());v.put("disponibilidade",i.disponibilidade());v.put("ativo",i.ativo());v.put("observacoes",i.observacoes());
            items.add(v);
        }
        Map<String,Object> out=new LinkedHashMap<>(catalogMeta(c));
        out.put("pagamento",c.pagamento());
        out.putAll(page("itens",items,args));return out;
    }

    private Object updateCatalog(String company,Map<String,Object> args){
        allowFields(args,CATALOG_FIELDS,"versao");
        long version=integer(args,"versao",0,9_007_199_254_740_991L,true,0);
        Map<String,Object> edit=patch(args,CATALOG_FIELDS);requirePatch(edit);
        BusinessCatalog c=catalog.get(company);
        if(c.versao()!=version)throw CrmException.conflict("A versão do perfil comercial mudou. Consulte novamente.");
        // A patch preserves every catalog item and payment condition. Version guards against another editor.
        BusinessCatalog requested=new BusinessCatalog(version,or(edit,"segmento",c.segmento()),or(edit,"publico",c.publico()),or(edit,"regioes",c.regioes()),or(edit,"horarios",c.horarios()),
            c.pagamento(),or(edit,"garantias",c.garantias()),or(edit,"regras",c.regras()),c.itens());
        BusinessCatalog saved=catalog.save(company,requested);
        return Map.of("sucesso",true,"perfil_comercial",catalogMeta(saved));
    }

    private static Map<String,Object> catalogMeta(BusinessCatalog c){
        return Map.of("versao",c.versao(),"segmento",c.segmento(),"publico",c.publico(),"regioes",c.regioes(),"horarios",c.horarios(),"garantias",c.garantias(),"regras",c.regras());
    }

    private static String or(Map<String,Object> edit,String key,String current){return (String)edit.getOrDefault(key,current);}

    private static Map<String,Object> fields(Map<String,Object> value,String... keys){
        Map<String,Object> out=new LinkedHashMap<>();
        for(String k:keys)if(value.containsKey(k))out.put(k,value.get(k));return out;
    }

    private static Map<String,Object> page(String key,List<Map<String,Object>> rows,Map<String,Object> args){
        int start=(int)integer(args,"inicio",0,10_000,false,0),limit=(int)integer(args,"limite",1,50,false,20);
        int from=Math.min(start,rows.size()),to=Math.min(from+limit,rows.size());
        Map<String,Object> out=new LinkedHashMap<>();
        out.put(key,rows.subList(from,to));out.put("total",rows.size());out.put("inicio",from);out.put("limite",limit);out.put("proximo_inicio",to<rows.size()?to:null);
        return out;
    }

    private static void only(Map<String,Object> args,String... keys){
        Set<String> allowed=Set.of(keys);
        if(!allowed.containsAll(args.keySet()))throw bad();
    }

    private static void allowFields(Map<String,Object> args,Map<String,Integer> fields,String... additional){
        var allowed=new HashSet<>(fields.keySet());allowed.addAll(List.of(additional));
        if(!allowed.containsAll(args.keySet()))throw bad();
    }

    private static Map<String,Object> patch(Map<String,Object> args,Map<String,Integer> fields){
        Map<String,Object> edit=new LinkedHashMap<>();
        fields.forEach((k,max)->{if(args.containsKey(k))edit.put(k,optionalText(args,k,max));});return edit;
    }

    private static void requirePatch(Map<String,Object> edit){if(edit.isEmpty())throw CrmException.invalid("Informe ao menos um campo a atualizar.");}

    private static String optionalText(Map<String,Object> args,String key,int max){
        if(!args.containsKey(key))return null;
        Object value=args.get(key);
        if(!(value instanceof String s)||s.length()>max||s.indexOf(0)>=0)throw bad();
        return s.strip();
    }

    private static String requiredText(Map<String,Object> args,String key,int max){
        String value=optionalText(args,key,max);
        if(value==null||value.isBlank())throw bad();return value;
    }

    private static String optionalEnum(Map<String,Object> args,String key,Set<String> allowed){
        if(!args.containsKey(key))return null;return requiredEnum(args,key,allowed);
    }

    private static String requiredEnum(Map<String,Object> args,String key,Set<String> allowed){
        String v=requiredText(args,key,30);if(!allowed.contains(v))throw bad();return v;
    }

    private static String uuid(Map<String,Object> args,String key){
        String v=requiredText(args,key,36);
        if(!v.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))throw bad();
        return v.toLowerCase(Locale.ROOT);
    }

    private static boolean flag(Map<String,Object> args,String key){
        if(!args.containsKey(key))return false;
        if(!(args.get(key) instanceof Boolean b))throw bad();return b;
    }

    private static long integer(Map<String,Object> args,String key,long min,long max,boolean required,long fallback){
        if(!args.containsKey(key)){if(required)throw bad();return fallback;}
        Object v=args.get(key);
        if(!(v instanceof Number n))throw bad();
        double d=n.doubleValue();long number=n.longValue();
        if(!Double.isFinite(d)||d!=(double)number||number<min||number>max)throw bad();
        return number;
    }

    private static CrmException bad(){return CrmException.invalid("Parâmetros inválidos ou campos não permitidos para a ferramenta MCP.");}
}
