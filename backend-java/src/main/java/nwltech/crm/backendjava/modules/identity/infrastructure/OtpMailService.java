package nwltech.crm.backendjava.modules.identity.infrastructure;


import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.mail.*;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class OtpMailService implements nwltech.crm.backendjava.modules.identity.domain.VerificationMailer {
    private final String host,user,password,from,tls;private final int port;private final boolean enabled;
    public OtpMailService(@Value("${crm.mail.enabled:false}")boolean enabled,@Value("${crm.mail.host:}")String host,@Value("${crm.mail.port:587}")int port,
       @Value("${crm.mail.user:}")String user,@Value("${crm.mail.password:}")String password,@Value("${crm.mail.from:}")String from,@Value("${crm.mail.tls:starttls}")String tls){
        this.enabled=enabled;this.host=host;this.port=port;this.user=user;this.password=password;this.from=from;this.tls=tls;
    }
    public boolean available(){return enabled&&!host.isBlank()&&!user.isBlank()&&!password.isBlank()&&!from.isBlank()&&port>0&&port<65536&&("ssl".equals(tls)||"starttls".equals(tls));}
    public void send(String email,String code){
        if(!available())throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Envio de e-mail desabilitado neste ambiente.");
        var sender=new JavaMailSenderImpl();sender.setHost(host);sender.setPort(port);sender.setUsername(user);sender.setPassword(password);sender.setDefaultEncoding("UTF-8");
        Properties props=sender.getJavaMailProperties();props.put("mail.smtp.auth","true");props.put("mail.smtp.ssl.checkserveridentity","true");
        props.put("mail.smtp.connectiontimeout","8000");props.put("mail.smtp.timeout","8000");props.put("mail.smtp.writetimeout","8000");
        if("ssl".equals(tls))props.put("mail.smtp.ssl.enable","true");else{props.put("mail.smtp.starttls.enable","true");props.put("mail.smtp.starttls.required","true");}
        var message=new SimpleMailMessage();message.setFrom(from);message.setTo(email);message.setSubject("Seu código de confirmação do NWL Tech CRM");
        message.setText("Seu código é "+code+". Ele vale por 10 minutos.\n\nSe você não solicitou esse código, ignore esta mensagem.");
        try{sender.send(message);}catch(MailException e){throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível enviar o e-mail.");}
    }
}




