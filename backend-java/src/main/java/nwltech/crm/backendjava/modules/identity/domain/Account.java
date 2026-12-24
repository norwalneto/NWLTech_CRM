package nwltech.crm.backendjava.modules.identity.domain;


import java.util.Map;

public record Account(String id, String companyId, String email, String role) {
    public boolean master() { return "master".equals(role); }
    public Map<String,Object> publicView() {
        return Map.of("id",id,"empresa_id",companyId,"email",email,"papel",master()?"admin":role,
          "revisao","reviewer".equals(role),"pode_buscar",master());
    }
}


