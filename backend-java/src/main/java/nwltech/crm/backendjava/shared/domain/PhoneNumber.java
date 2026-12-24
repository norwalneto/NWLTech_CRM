package nwltech.crm.backendjava.shared.domain;
public final class PhoneNumber{
    private PhoneNumber(){}
    /** Canonical E.164-like digits; normalize equivalent Brazilian WA mobile IDs. */
    public static String canonical(String raw){
        String input=raw==null?"":raw.strip(),digits=input.replaceAll("[^0-9]","");
        if(input.startsWith("00"))digits=digits.substring(2);
        else if(!input.startsWith("+")&&(digits.length()==10||digits.length()==11))digits="55"+digits;
        if(digits.matches("55[1-9][1-9][6-9][0-9]{7}"))digits=digits.substring(0,4)+"9"+digits.substring(4);
        return digits.length()>=8&&digits.length()<=15?digits:null;
    }
    public static String whatsappLink(String raw){String number=canonical(raw);return number==null?"":"https://wa.me/"+number;}
}

