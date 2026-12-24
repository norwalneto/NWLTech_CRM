/** Client-side normalization mirrors Java PhoneNumber only for matching/filter hints. Backend remains authoritative. */
export function canonicalPhone(raw?:string|null):string|null{
  const input=(raw??'').trim();let digits=input.replace(/[^0-9]/g,'');
  if(input.startsWith('00'))digits=digits.slice(2);
  else if(!input.startsWith('+')&&(digits.length===10||digits.length===11))digits='55'+digits;
  if(/^55[1-9][1-9][6-9][0-9]{7}$/.test(digits))digits=digits.slice(0,4)+'9'+digits.slice(4);
  return digits.length>=8&&digits.length<=15?digits:null;
}
export function phoneEquivalent(a?:string|null,b?:string|null):boolean{
  const left=canonicalPhone(a),right=canonicalPhone(b);return !!left&&left===right;
}
export function normalizedText(value?:string|null):string{return (value??'').trim().toLocaleLowerCase('pt-BR').normalize('NFD').replace(/\p{Diacritic}/gu,'');}
export function matchesContact(query:string,texts:(string|null|undefined)[],phones:(string|null|undefined)[]):boolean{
  const key=normalizedText(query);if(!key)return true;
  if(texts.some(t=>normalizedText(t).includes(key)))return true;
  const digits=key.replace(/\D/g,'');
  return !!digits&&/^[0-9+()\s.-]+$/.test(key)&&phones.some(p=>(p??'').replace(/\D/g,'').includes(digits)||(canonicalPhone(p)??'').includes(digits));
}
export function safeWebsite(raw?:string|null):string|null{
  try{const url=new URL(raw??'');return ['http:','https:'].includes(url.protocol)?url.href:null;}catch{return null;}
}

