# Migração local do NWL Tech CRM

A versão Python e o frontend em produção permanecem intactos. O backend-java será a implementação principal, com Java 21/Spring Boot, MySQL e autenticação e autorização por empresa e usuário. Python ficará restrito ao processamento de IA e ao Buscador. O Java será dono dos dados, regras de domínio, autenticação, WhatsApp e webhooks, e chamará o serviço Python por API interna autenticada.

Etapas: inventário dos contratos existentes; autenticação/permissões e persistência; leads e clientes; WhatsApp e cadastro incorporado com testes de assinatura/idempotência; IA/Buscador; testes de integração com dados fictícios; frontend Angular. Não conectar o banco de produção nem enviar mensagens reais em testes. URLs e chaves de produção não serão copiadas para a refatoração.
