package nwltech.crm.backendjava.modules.identity.web;
import nwltech.crm.backendjava.modules.identity.domain.Account;
public record AccountView(String id,String empresa_id,String email,String papel,boolean revisao,boolean pode_buscar,String papel_legado,boolean compartilhada){
    public static AccountView from(Account a){return new AccountView(a.id(),a.companyId(),a.email(),a.master()?"admin":a.role(),"reviewer".equals(a.role()),a.master(),a.master()?"admin":"owner".equals(a.role())?"empresa":"revisor",false);}
}


