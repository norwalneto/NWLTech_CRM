package nwltech.crm.backendjava.shared.web;


import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice
@Profile({"dev","prod"})
public class CrmErrors {
    @ExceptionHandler(CrmException.class)
    ResponseEntity<Map<String,String>> expected(CrmException e) {
        return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).body(Map.of("detail",e.getMessage()));
    }
    @ExceptionHandler(nwltech.crm.backendjava.shared.domain.DomainValidationException.class)
    ResponseEntity<Map<String,String>> domain(nwltech.crm.backendjava.shared.domain.DomainValidationException ex){return ResponseEntity.badRequest().body(Map.of("detail",ex.getMessage()));}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    ResponseEntity<Map<String,String>> invalid(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("detail","Confira os campos informados."));
    }
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String,String>> unavailable(DataAccessException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("detail","Banco de dados indisponível. Tente novamente."));
    }
}




