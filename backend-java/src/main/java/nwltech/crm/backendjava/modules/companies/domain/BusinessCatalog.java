package nwltech.crm.backendjava.modules.companies.domain;

import java.util.*;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;

/** Structured, business-specific facts; no customer records or credentials. */
public record BusinessCatalog(long versao,String segmento,String publico,String regioes,String horarios,
    String pagamento,String garantias,String regras,List<Item> itens) {
    public static final String STORAGE_NAME="__nwl_perfil_comercial_v1.json";
    public static final int MAX_ITEMS=60;
    private static final Set<String> TYPES=Set.of("SERVICO","PRODUTO","EQUIPAMENTO","MATERIAL","SOFTWARE");
    private static final Set<String> PRICES=Set.of("CONSULTA","FIXO","A_PARTIR_DE","NAO_INFORMAR");
    private static final Set<String> AVAILABILITY=Set.of("SOB_CONSULTA","DISPONIVEL","INDISPONIVEL");
    public static BusinessCatalog empty(){return new BusinessCatalog(0,"","","","","","","",List.of());}
    private static String clean(String s,int max){s=Objects.toString(s,"").strip();if(s.length()>max)throw new DomainValidationException("Campo excede o limite permitido.");return s;}
    public BusinessCatalog {
        if(versao<0)throw new DomainValidationException("Versão inválida.");
        segmento=clean(segmento,200);publico=clean(publico,500);regioes=clean(regioes,500);horarios=clean(horarios,500);
        pagamento=clean(pagamento,1000);garantias=clean(garantias,1000);regras=clean(regras,2000);
        itens=itens==null?List.of():List.copyOf(itens);
        if(itens.size()>MAX_ITEMS)throw new DomainValidationException("Cadastre até "+MAX_ITEMS+" itens.");
        Set<String> ids=new HashSet<>();
        for(Item item:itens)if(!ids.add(item.id()))throw new DomainValidationException("Item duplicado.");
    }
    public BusinessCatalog nextVersion(long revision){return new BusinessCatalog(revision,segmento,publico,regioes,horarios,pagamento,garantias,regras,itens);}
    public record Item(String id,String tipo,String nome,String categoria,String marca,String modelo,String codigo,
        String descricao,String unidade,String modalidade_preco,String preco,String disponibilidade,boolean ativo,String observacoes) {
        public Item {
            id=clean(id,36);if(!id.matches("[0-9a-fA-F-]{36}"))throw new DomainValidationException("Identificador de item inválido.");
            tipo=clean(tipo,25);if(!TYPES.contains(tipo))throw new DomainValidationException("Escolha um tipo válido.");
            nome=clean(nome,160);if(nome.isBlank())throw new DomainValidationException("Informe o nome de cada item.");
            categoria=clean(categoria,100);marca=clean(marca,100);modelo=clean(modelo,100);codigo=clean(codigo,80);
            descricao=clean(descricao,800);unidade=clean(unidade,60);observacoes=clean(observacoes,500);
            modalidade_preco=clean(modalidade_preco,25);if(!PRICES.contains(modalidade_preco))throw new DomainValidationException("Escolha a forma de informar o preço.");
            preco=clean(preco,16).replace(',','.');
            if(Set.of("FIXO","A_PARTIR_DE").contains(modalidade_preco)){
                if(!preco.matches("[0-9]{1,9}(\\.[0-9]{1,2})?"))throw new DomainValidationException("Informe um preço válido em reais.");
            }else preco="";
            disponibilidade=clean(disponibilidade,25);if(!AVAILABILITY.contains(disponibilidade))throw new DomainValidationException("Informe a disponibilidade.");
        }
    }
    public String summary(){
        if(versao==0)return "";
        StringBuilder b=new StringBuilder("Perfil comercial cadastrado: ");
        if(!segmento.isBlank())b.append(segmento).append(". ");
        for(Item i:itens){if(!i.ativo()||b.length()+i.nome().length()+i.tipo().length()+4>1400)continue;b.append(i.tipo()).append(": ").append(i.nome()).append("; ");}
        if(!regioes.isBlank()&&b.length()+regioes.length()<1750)b.append("Regiões: ").append(regioes).append(". ");
        if(b.length()+horarios.length()<1900&&!horarios.isBlank())b.append("Horários: ").append(horarios);
        return b.toString();
    }
    /** Only active entries and confirmed facts are included in AI context. */
    public String customerContext(){
        if(versao==0)return "";
        StringBuilder b=new StringBuilder("PERFIL COMERCIAL CADASTRADO PELA EMPRESA. Não invente dados, estoque, preços ou garantias.\n");
        add(b,"Segmento",segmento);add(b,"Público atendido",publico);add(b,"Regiões atendidas",regioes);add(b,"Horários",horarios);
        add(b,"Condições de pagamento",pagamento);add(b,"Garantias",garantias);add(b,"Regras de atendimento",regras);
        for(Item i:itens){if(!i.ativo())continue;
            b.append("\n").append(i.tipo()).append(" · ").append(i.nome()).append("\n");
            add(b,"Categoria",i.categoria());add(b,"Marca",i.marca());add(b,"Modelo",i.modelo());add(b,"Código",i.codigo());
            add(b,"Descrição",i.descricao());add(b,"Unidade",i.unidade());
            String valor=switch(i.modalidade_preco()){case "FIXO"->"R$ "+i.preco();case "A_PARTIR_DE"->"A partir de R$ "+i.preco();case "CONSULTA"->"Sob consulta";default->"Não divulgar preço; encaminhar para orçamento";};
            add(b,"Preço",valor);add(b,"Disponibilidade",i.disponibilidade().replace('_',' '));add(b,"Observações",i.observacoes());
        }
        return b.toString();
    }
    private static void add(StringBuilder b,String label,String value){if(!value.isBlank())b.append(label).append(": ").append(value).append("\n");}
}
