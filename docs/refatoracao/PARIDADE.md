# Auditoria de paridade — Python legado → Spring Boot + Angular

## Contratos e funcionalidades revisados
| Área | Legado | Refatoração local |
|---|---|---|
| Identidade | Login/logout, sessão, recuperação, convites, cadastro de revisão | JWT Spring Security, convites e OTP, registro username de revisão com expiração e flag local, aliases /revisao/api e escopo de empresa |
| Leads | Cadastro manual, edição, etapas, pesquisa e filtros, limpar sem telefone, exportar CSV | Mesmas operações; deduplicação por telefone/empresa; erros de duplicata explícitos; indicadores de site preservados e links seguros |
| Painel | Contagem e pipeline | Métricas persistidas, prioridades/tarefas e fechados; sem números fictícios |
| WhatsApp | Lista/histórico, leitura, arquivamento, mensagens, modelos, configuração, recebimento, coexistência | Contratos de conversas preservados; catálogo paginado com completude, corpo/status; metadados do canal via V6; webhook HMAC e deduplicação de mensagens/eco; janela de 24h; fluxos incorporados migrados |
| IA | Atendimento, configuração, materiais, simulação, sugestões e pausa | Compatibilidade de histórico e limites, RAG lexical legado com sinônimos e ranking, materiais BOM/controles/duplicidade, handoff e pausa. Java controla execução; inteligência do core fica separada e opt-in |
| Busca | Apify Google Maps, nicho/cidade/estado, sem site, dedup | Worker Python equivalente, autorização master e validação do banco primeiro; limite 80 e raio informativo (não aplicado pelo ator) |

## Diferenças deliberadas
- Revisão: não compartilhamos o canal principal da NWL Tech. Reviewer é tenant isolado, sem Buscador. A revisão real exige um número de teste dedicado, username designado e lista explícita de destinatários; as flags começam desligadas. Não houve inscrição, envio, configuração de número ou aprovação solicitada.
- Tokens Meta/OpenAI e app secret ficam cifrados/ambiente servidor; não são devolvidos ao navegador. Chave Apify só no worker autorizado; não aceita override arbitrário do navegador.
- Novo banco usa tabelas crm_v2_* e Flyway. Nenhuma conta, mensagem, lead ou credencial da produção foi copiada. Migração de dados reais ficará para etapa posterior após autorização.
- Integrações externas e respostas automáticas desabilitadas por padrão. Teste local não implica validação de pagamentos, APIs ou Meta App Review.
- O frontend Angular substitui a interface antiga, mas o legado permanece preservado. Rotas históricas principais e aliases de revisão foram conferidos no código. 
- Para envio de texto sem janela, exige template aprovado, conforme política da Meta; não tenta enviar texto para contatos sem conversa aberta.

## Validação
Auditoria por leitura de fontes, contratos e checagem de compilação estática. Testes de isolamento, cadastro reviewer, material BOM/duplicidade, presença online e templates com gateway fictício preparados; testes runtime não executados a pedido. Worker: 17 cenários mockados preparados; nenhuma chamada real. O build Maven completo e operação no navegador dependem da próxima rodada de testes no dev.


Conferência estática de 105 fontes Java incluindo specs/testes, Angular app e specs + SCSS, e 16 fontes Python concluída sem erros. Nenhum teste runtime executado. O guia RODAR-LOCAL.md contém os comandos para o desenvolvimento local.
