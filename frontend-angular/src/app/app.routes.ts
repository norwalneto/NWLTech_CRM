import { Routes } from '@angular/router';
import { authenticated, masterOnly } from './core/guards';
export const routes:Routes=[
  {path:'cadastro-empresa',loadComponent:()=>import('./features/signup').then(m=>m.SignupPage),title:'Cadastro | NWL Tech CRM'},
  {path:'recuperar',loadComponent:()=>import('./features/recovery').then(m=>m.RecoveryPage),title:'Acesso | NWL Tech CRM'},
  {path:'login',pathMatch:'full',redirectTo:'entrar'},
  {path:'revisao/login',pathMatch:'full',redirectTo:'entrar'},
  {path:'revisao/cadastro',loadComponent:()=>import('./features/review-signup').then(m=>m.ReviewSignupPage),title:'Cadastro de teste | NWL Tech CRM'},
  {path:'revisao',pathMatch:'full',redirectTo:'painel'},
  {path:'mcp/autorizar',loadComponent:()=>import('./features/mcp-consent').then(m=>m.McpConsentPage),title:'Autorizar integração | NWL Tech CRM'},
  {path:'entrar',loadComponent:()=>import('./features/login').then(m=>m.LoginPage),title:'Entrar | NWL Tech CRM'},
  {path:'',canActivate:[authenticated],loadComponent:()=>import('./layout/shell').then(m=>m.Shell),children:[
    {path:'painel',loadComponent:()=>import('./features/overview').then(m=>m.OverviewPage),title:'Visão geral | NWL Tech CRM'},
    {path:'pipeline',loadComponent:()=>import('./features/leads').then(m=>m.LeadsPage),data:{mode:'pipeline'},title:'Kanban | NWL Tech CRM'},
    {path:'clientes',loadComponent:()=>import('./features/leads').then(m=>m.LeadsPage),data:{mode:'clients'},title:'Clientes | NWL Tech CRM'},
    {path:'modelos',loadComponent:()=>import('./features/templates').then(m=>m.TemplatesPage),title:'Modelos WhatsApp | NWL Tech CRM'},
    {path:'atendimento',loadComponent:()=>import('./features/inbox').then(m=>m.InboxPage),title:'WhatsApp | NWL Tech CRM'},
    {path:'tarefas',loadComponent:()=>import('./features/tasks').then(m=>m.TasksPage),title:'Minha agenda | NWL Tech CRM'},
    {path:'whatsapp/conectar',pathMatch:'full',redirectTo:'conectar-whatsapp'},
    {path:'conectar-whatsapp',loadComponent:()=>import('./features/embedded').then(m=>m.EmbeddedPage),title:'Conexão WhatsApp | NWL Tech CRM'},
    {path:'ajustes',loadComponent:()=>import('./features/settings').then(m=>m.SettingsPage),title:'Configurações | NWL Tech CRM'},
    {path:'inteligencia',loadComponent:()=>import('./features/intelligence').then(m=>m.IntelligencePage),title:'Inteligência | NWL Tech CRM'},
    {path:'buscador',canActivate:[masterOnly],loadComponent:()=>import('./features/search').then(m=>m.SearchPage),title:'Buscador | NWL Tech CRM'},
    {path:'',pathMatch:'full',redirectTo:'painel'}
  ]},
  {path:'**',redirectTo:'painel'}
];





