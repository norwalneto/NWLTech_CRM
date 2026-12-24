import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {provideHttpClientTesting,HttpTestingController} from '@angular/common/http/testing';
import {Api,Session,arrayFrom,Account} from './api';
const account:Account={id:'teste',empresa_id:'empresa-teste',email:'teste@example.invalid',papel:'owner',revisao:false,pode_buscar:false};
describe('contrato de API local',()=>{
  beforeEach(()=>TestBed.configureTestingModule({providers:[provideHttpClient(),provideHttpClientTesting()]}));
  afterEach(()=>TestBed.inject(HttpTestingController).verify());
  it('não inventa uma lista vazia quando o formato do servidor está incorreto',()=>{expect(()=>arrayFrom({erro:'indevido'},'leads')).toThrow();expect(arrayFrom({leads:[]},'leads')).toEqual([]);});
  it('cria sessão por cookie e reconhece perfil não master',async()=>{
    const session=TestBed.inject(Session), http=TestBed.inject(HttpTestingController);const promise=session.login(account.email,'senha-ficticia');
    const request=http.expectOne('/api/auth/login');expect(request.request.withCredentials).toBe(true);expect(request.request.body.email).toBe(account.email);request.flush(account);await Promise.resolve();
    const sessionRequest=http.expectOne('/api/auth/sessao');expect(sessionRequest.request.withCredentials).toBe(true);sessionRequest.flush(account);
    await promise;expect(session.account()).toEqual(account);expect(session.master()).toBe(false);
  });
  it('usa API relativa para que o proxy local controle o destino',async()=>{const api=TestBed.inject(Api),http=TestBed.inject(HttpTestingController);const promise=api.get('/api/painel');const r=http.expectOne('/api/painel');expect(r.request.withCredentials).toBe(true);r.flush({total:0});expect(await promise).toEqual({total:0});});
});


