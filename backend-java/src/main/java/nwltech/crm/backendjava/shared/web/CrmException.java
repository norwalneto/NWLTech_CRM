package nwltech.crm.backendjava.shared.web;


import org.springframework.http.HttpStatus;

public class CrmException extends RuntimeException {
    private final HttpStatus status;
    public CrmException(HttpStatus status, String detail) { super(detail); this.status = status; }
    public HttpStatus status() { return status; }
    public static CrmException invalid(String detail) { return new CrmException(HttpStatus.BAD_REQUEST, detail); }
    public static CrmException unauthorized() { return new CrmException(HttpStatus.UNAUTHORIZED, "Sessão inválida ou expirada."); }
    public static CrmException forbidden() { return new CrmException(HttpStatus.FORBIDDEN, "Ação não permitida."); }
    public static CrmException notFound() { return new CrmException(HttpStatus.NOT_FOUND, "Registro não encontrado."); }
    public static CrmException conflict(String detail) { return new CrmException(HttpStatus.CONFLICT, detail); }
}


